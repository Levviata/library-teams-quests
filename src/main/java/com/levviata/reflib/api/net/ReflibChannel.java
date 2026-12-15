/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.api.net;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nullable;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;

import com.levviata.reflib.impl.net.Envelope;
import com.levviata.reflib.impl.net.IncomingLimiter;
import com.levviata.reflib.impl.net.LogThrottle;
import com.levviata.reflib.impl.net.MessageRegistry;
import com.levviata.reflib.impl.net.NetLimits;
import com.levviata.reflib.impl.net.Reassembler;

public final class ReflibChannel {

    private static final Logger LOGGER = LogManager.getLogger("reflib/net");
    private static final Set<String> USED_NAMES = new HashSet<>();
    private static final String CLIENT_SENDER = "server";
    /** How often the timer drops stale fragments and idle limiter state, in ticks. */
    private static final int SWEEP_TICKS = 100;

    public record Context(Side side, @Nullable EntityPlayerMP sender) {}

    @FunctionalInterface
    public interface Handler<M extends ReflibMessage> {
        void handle(M message, Context context);
    }

    private final String name;
    private final MessageRegistry registry;
    private final SimpleNetworkWrapper wrapper;
    private final AtomicInteger nextTransfer = new AtomicInteger();
    private final NetLimits limits;
    private final Reassembler<Object> reassembler;
    /** What clients send to the server. The server's own traffic to clients never goes through it. */
    private final IncomingLimiter<UUID> limiter;
    private final LogThrottle malformedLog;
    private final LogThrottle floodLog;
    private final LogThrottle backlogLog;
    private volatile boolean warnedSignature;
    private int serverSweep;
    private int clientSweep;

    private ReflibChannel(String name, String protocolVersion) {
        this.name = name;
        this.registry = new MessageRegistry(name, protocolVersion);
        this.limits = loadLimits();
        this.reassembler = new Reassembler<>(MessageRegistry.MAX_FRAGMENTS, MessageRegistry.MAX_MESSAGE_BYTES,
                MessageRegistry.MAX_FRAGMENT_BYTES, limits.maxPendingTransfers, limits.maxBytesPerSender, limits.maxBytesTotal);
        this.limiter = new IncomingLimiter<>(limits);
        this.malformedLog = new LogThrottle(limits.warnIntervalSeconds);
        this.floodLog = new LogThrottle(limits.warnIntervalSeconds);
        this.backlogLog = new LogThrottle(limits.warnIntervalSeconds);
        this.wrapper = NetworkRegistry.INSTANCE.newSimpleChannel(name);
        EnvelopeHandler handler = new EnvelopeHandler();
        wrapper.registerMessage(handler, Envelope.class, 0, Side.CLIENT);
        wrapper.registerMessage(handler, Envelope.class, 1, Side.SERVER);
        MinecraftForge.EVENT_BUS.register(this);
    }

    private static NetLimits loadLimits() {
        try {
            File dir = Loader.instance().getConfigDir();
            return dir == null ? NetLimits.defaults() : NetLimits.load(dir);
        } catch (RuntimeException ex) {
            LOGGER.warn("Cannot read the network limits file, using the defaults: {}", ex.getMessage());
            return NetLimits.defaults();
        }
    }

    public static ReflibChannel create(String modId) {
        return create(modId, "1");
    }

    public static ReflibChannel create(String modId, String protocolVersion) {
        if (modId == null || modId.isEmpty() || modId.length() > 20) {
            throw new IllegalArgumentException("Channel name must be 1-20 characters, got '" + modId + "'");
        }
        synchronized (USED_NAMES) {
            if (!USED_NAMES.add(modId)) {
                throw new IllegalStateException("A reflib channel named '" + modId + "' already exists");
            }
        }
        return new ReflibChannel(modId, protocolVersion);
    }

    public <M extends ReflibMessage> ReflibChannel register(Class<M> type, Side receiver, Handler<M> handler) {
        registry.register(type, receiver, handler);
        return this;
    }

    /** Registers a message with what it may cost its receiver; see {@link MessageLimit}. */
    public <M extends ReflibMessage> ReflibChannel register(Class<M> type, Side receiver, Handler<M> handler, MessageLimit limit) {
        registry.register(type, receiver, handler, limit);
        return this;
    }

    public void sendToServer(ReflibMessage message) {
        for (Envelope frame : frames(message, Side.SERVER)) {
            wrapper.sendToServer(frame);
        }
    }

    public void sendTo(ReflibMessage message, EntityPlayerMP player) {
        for (Envelope frame : frames(message, Side.CLIENT)) {
            wrapper.sendTo(frame, player);
        }
    }

    public void sendToAll(ReflibMessage message) {
        for (Envelope frame : frames(message, Side.CLIENT)) {
            wrapper.sendToAll(frame);
        }
    }

    private List<Envelope> frames(ReflibMessage message, Side expectedReceiver) {
        int id = registry.idOf(message.getClass());
        if (registry.receiverOf(id) != expectedReceiver) {
            throw new IllegalArgumentException(message.getClass().getName() + " is registered for "
                    + registry.receiverOf(id) + " but was sent to " + expectedReceiver);
        }
        List<byte[]> parts = MessageRegistry.split(registry.encode(message));
        int signature = registry.signature();
        int transfer = nextTransfer.getAndIncrement();
        List<Envelope> out = new java.util.ArrayList<>(parts.size());
        for (int i = 0; i < parts.size(); i++) {
            out.add(new Envelope(id, signature, transfer, i, parts.size(), parts.get(i)));
        }
        return out;
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.player.getUniqueID();
        reassembler.clear(id);
        limiter.clear(id);
    }

    @SubscribeEvent
    public void onClientDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        reassembler.clear(CLIENT_SENDER);
        // On an integrated server this is also the server going away; work it still had waiting will never run.
        limiter.reset();
    }

    /** Drops fragments nobody finished and limiter state nobody needs, so neither waits for the next packet to be cleaned. */
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && ++serverSweep >= SWEEP_TICKS) {
            serverSweep = 0;
            sweep();
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && ++clientSweep >= SWEEP_TICKS) {
            clientSweep = 0;
            sweep();
        }
    }

    private void sweep() {
        reassembler.sweep(System.currentTimeMillis());
        limiter.sweep(System.nanoTime());
    }

    private static void warn(LogThrottle throttle, String message, Object... args) {
        long held = throttle.admit(System.nanoTime());
        if (held >= 0) {
            LOGGER.warn(held > 0 ? message + " ({} more like it were not logged)" : message,
                    held > 0 ? append(args, held) : args);
        }
    }

    private static Object[] append(Object[] args, Object extra) {
        Object[] out = java.util.Arrays.copyOf(args, args.length + 1);
        out[args.length] = extra;
        return out;
    }

    private final class EnvelopeHandler implements IMessageHandler<Envelope, IMessage> {
        @Override
        public IMessage onMessage(Envelope frame, MessageContext ctx) {
            Side side = ctx.side;
            EntityPlayerMP sender = side == Side.SERVER ? ctx.getServerHandler().player : null;
            UUID player = sender != null ? sender.getUniqueID() : null;
            Object key = sender != null ? player : CLIENT_SENDER;
            long nowNanos = System.nanoTime();

            // First, before anything is put together or decoded. Only what clients send is limited.
            if (player != null && limiter.admitFrame(player, frame.payload.length, nowNanos) != IncomingLimiter.Verdict.OK) {
                if (frame.count > 1) {
                    reassembler.abandon(key, frame.transfer);
                }
                refused(sender, player, ctx, nowNanos);
                return null;
            }
            if (frame.signature != registry.signature()) {
                if (!warnedSignature) {
                    warnedSignature = true;
                    LOGGER.warn("[{}] ignoring messages from a peer with a different message set or protocol version "
                            + "(different mod versions installed on client and server?)", name);
                }
                return null;
            }
            // An id that is unknown, or addressed to the other side, is refused before a fragment of it is kept.
            if (!registry.acceptsOn(frame.id, side)) {
                warn(malformedLog, "[{}] dropped a message with id {} that is not addressed to the {}", name, frame.id, side);
                return null;
            }
            MessageLimit limit = registry.limitOf(frame.id);
            if (player != null) {
                boolean first = frame.count <= 1 || !reassembler.isPending(key, frame.transfer);
                if (first && limiter.admitMessage(player, frame.id, limit.expensive(), limit.burst(), limit.perSecond(), nowNanos)
                        != IncomingLimiter.Verdict.OK) {
                    refused(sender, player, ctx, nowNanos);
                    return null;
                }
            }
            ReflibMessage message;
            try {
                int maxBytes = player != null ? limit.maxBytes() : MessageRegistry.MAX_MESSAGE_BYTES;
                byte[] whole = reassembler.accept(key, frame.transfer, frame.id, maxBytes, frame.index, frame.count,
                        frame.payload, System.currentTimeMillis());
                if (whole == null) {
                    return null;
                }
                message = registry.decode(frame.id, whole, side);
            } catch (IllegalArgumentException ex) {
                warn(malformedLog, "[{}] dropped message: {}", name, ex.getMessage());
                return null;
            }
            Handler<ReflibMessage> handler = registry.handlerOf(frame.id);
            // A slot is taken now and given back when the work has run, so the server's task list holds only a bounded
            // amount of what a client sent. When there is no room the message is dropped: that is the backpressure.
            IncomingLimiter.Ticket ticket = null;
            if (player != null) {
                ticket = limiter.tryBeginTask(player, nowNanos);
                if (ticket == null) {
                    warn(backlogLog, "[{}] the server is behind on requests from clients; dropping messages from {}", name,
                            sender.getName());
                    refused(sender, player, ctx, nowNanos);
                    return null;
                }
            }
            IncomingLimiter.Ticket slot = ticket;
            try {
                FMLCommonHandler.instance().getWorldThread(ctx.netHandler).addScheduledTask(() -> {
                    try {
                        handler.handle(message, new Context(side, sender));
                    } catch (RuntimeException ex) {
                        LOGGER.error("[{}] handler for {} failed", name, message.getClass().getName(), ex);
                    } finally {
                        if (slot != null) {
                            slot.release();
                        }
                    }
                });
            } catch (RuntimeException ex) {
                if (slot != null) {
                    slot.release();
                }
                throw ex;
            }
            return null;
        }

        /** One line per interval however many were refused; a player who keeps going is disconnected. */
        private void refused(EntityPlayerMP sender, UUID player, MessageContext ctx, long nowNanos) {
            warn(floodLog, "[{}] refusing requests from {}: over the request rate or the server is behind", name, sender.getName());
            if (limiter.shouldDisconnect(player, nowNanos)) {
                LOGGER.warn("[{}] disconnecting {} for sending far more requests than the server accepts", name, sender.getName());
                ctx.getServerHandler().disconnect(new TextComponentString("Disconnected: too many requests"));
            }
        }
    }
}

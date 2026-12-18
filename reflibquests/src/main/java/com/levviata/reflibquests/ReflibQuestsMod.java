/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.AdvancementEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLLoadCompleteEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartedEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;

import com.levviata.reflib.api.project.ReflibProjects;
import com.levviata.reflibquests.game.QuestCommand;
import com.levviata.reflibquests.game.QuestServer;

@Mod(modid = ReflibQuestsMod.ID, name = "Referred Quests", version = ReflibQuestsMod.VERSION,
        dependencies = "required-after:reflib")
public class ReflibQuestsMod {

    public static final String ID = "reflibquests";
    public static final String VERSION = "1.2.0";
    public static final Logger LOGGER = LogManager.getLogger("reflibquests");

    public static final net.minecraft.item.Item QUEST_BOOK = new QuestBookItem();
    public static final net.minecraft.item.Item LOOT_CRATE = new LootCrateItem();
    public static final net.minecraft.item.Item PARTIAL_BUCKET = new PartialBucketItem();

    private int serverTicks;

    @SubscribeEvent
    public void registerItems(net.minecraftforge.event.RegistryEvent.Register<net.minecraft.item.Item> event) {
        event.getRegistry().register(QUEST_BOOK);
        event.getRegistry().register(LOOT_CRATE);
        event.getRegistry().register(PARTIAL_BUCKET);
    }

    private static java.util.List<String> manifest(String name) {
        String resource = "/ftb-asset-manifests/" + name + ".txt";
        try (java.io.InputStream in = ReflibQuestsMod.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("missing " + resource);
            }
            java.util.List<String> out = new java.util.ArrayList<>();
            for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\\R")) {
                if (!line.isBlank()) {
                    out.add(line.trim());
                }
            }
            return out;
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("cannot read " + resource, ex);
        }
    }

    /**
     * The game's first resource reload, which is when AssetMover collects what to download, runs before pre-init,
     * so the FTB files have to be declared while the mod is being constructed.
     */
    @Mod.EventHandler
    public void construct(net.minecraftforge.fml.common.event.FMLConstructionEvent event) {
        // Art comes from FTB's own files, fetched by AssetMover at launch; nothing of FTB's is shipped.
        // Pinned CurseForge ids: FTB Quests 26.1.2.10 (project 289412, file 9456215), FTB Library 26.1.2.13
        // (project 404465, file 10385223). Regenerate the manifests with tools/gen-ftb-asset-manifest.sh when changing them.
        com.levviata.reflib.api.assets.SuppliedAssets.declareCurseForgeOptional(ID,
                "FTB Quests 26.1.2 (art for the quest map)", "289412", "9456215", manifest("ftbquests"));
        com.levviata.reflib.api.assets.SuppliedAssets.declareCurseForgeOptional(ID + ":ftblibrary",
                "FTB Library 26.1.2 (GUI art)", "404465", "10385223", manifest("ftblibrary"));
    }

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        ReflibProjects.register(ID, VERSION, 4);
        if (net.minecraftforge.fml.common.Loader.isModLoaded("ftblib")) {
            try {
                // Reflib Teams does nothing in this case; the teams are the ones FTB Library has
                com.levviata.reflibquests.ftb.FtbLibTeams.install();
                LOGGER.info("FTB Library is installed: quest progress is shared with FTB teams");
            } catch (IllegalStateException ex) {
                LOGGER.error("Another mod already provides teams; FTB teams will not be used: {}", ex.getMessage());
            }
        }
        net.minecraftforge.oredict.OreDictionary.registerOre("book", net.minecraft.init.Items.BOOK);
        com.levviata.reflibquests.net.QuestNet.init();
        com.levviata.reflibquests.game.FishingStats.init();
        MinecraftForge.EVENT_BUS.register(this);
        if (event.getSide() == Side.CLIENT) {
            com.levviata.reflibquests.client.ClientBootstrap.init();
        }
        LOGGER.info("Reflib Quests {} loaded", VERSION);
    }

    /** Permission nodes can only be declared once Forge has left pre-init. */
    @Mod.EventHandler
    public void init(net.minecraftforge.fml.common.event.FMLInitializationEvent event) {
        com.levviata.reflibquests.game.Permissions.register();
    }

    /** Every mod has registered its items by now, so the item selector's list can be built once, here, and not when it is first opened. */
    @Mod.EventHandler
    public void loadComplete(FMLLoadCompleteEvent event) {
        if (net.minecraftforge.fml.common.FMLCommonHandler.instance().getSide() == Side.CLIENT) {
            try {
                com.levviata.reflibquests.client.ClientBootstrap.warmItemCatalog();
            } catch (RuntimeException | LinkageError ex) {
                LOGGER.warn("Could not build the item selector's list at load; it is built when first opened: {}", ex.toString());
            }
        }
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new QuestCommand());
    }

    @Mod.EventHandler
    public void serverStarted(FMLServerStartedEvent event) {
        net.minecraft.server.MinecraftServer server = net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance();
        QuestServer.start(server);
        if (Boolean.getBoolean("reflibquests.smoke")) {
            String failure = com.levviata.reflibquests.game.Smoke.run(QuestServer.get());
            if (failure == null) {
                LOGGER.info("REFQUESTS-SMOKE: PASS");
            } else {
                LOGGER.error("REFQUESTS-SMOKE: FAIL - {}", failure);
            }
            server.initiateShutdown();
        }
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        QuestServer.stop();
    }

    @SubscribeEvent
    public void onLogin(net.minecraftforge.fml.common.gameevent.PlayerEvent.PlayerLoggedInEvent event) {
        QuestServer qs = QuestServer.get();
        if (qs != null && event.player instanceof EntityPlayerMP) {
            qs.syncPlayer((EntityPlayerMP) event.player);
            qs.deliverHeld((EntityPlayerMP) event.player);
            if (event.player.getHealth() > 0) {
                // A player who left on the death screen gets the book now, if the respawn did not already.
                giveKeptBooks(event.player);
            }
        }
    }

    @SubscribeEvent
    public void onLogout(net.minecraftforge.fml.common.gameevent.PlayerEvent.PlayerLoggedOutEvent event) {
        QuestServer qs = QuestServer.get();
        if (qs != null && event.player instanceof EntityPlayerMP) {
            qs.onPlayerLogout(event.player.getUniqueID());
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        QuestServer qs = QuestServer.get();
        if (qs != null && event.phase == TickEvent.Phase.END) {
            qs.tick(++serverTicks);
        }
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.side == Side.SERVER && event.player instanceof EntityPlayerMP) {
            QuestServer qs = QuestServer.get();
            if (qs != null) {
                qs.tracker().tick((EntityPlayerMP) event.player);
            }
        }
    }

    @SubscribeEvent
    public void onDrops(net.minecraftforge.event.entity.living.LivingDropsEvent event) {
        QuestServer qs = QuestServer.get();
        if (qs == null) {
            return;
        }
        com.levviata.reflibquests.model.QuestBook book = qs.book();
        net.minecraft.entity.EntityLivingBase dying = event.getEntityLiving();
        if (dying instanceof EntityPlayerMP) {
            if (!book.settings.getBool("drop_book_on_death", false)) {
                // Written to the player's tag file now, not kept in memory: leaving on the death screen, or the server
                // stopping there, must not lose the book. If it cannot be written, it drops like any item instead.
                java.util.List<net.minecraft.entity.item.EntityItem> books = new java.util.ArrayList<>();
                java.util.List<String> kept = new java.util.ArrayList<>();
                for (net.minecraft.entity.item.EntityItem drop : event.getDrops()) {
                    net.minecraft.item.ItemStack stack = drop.getItem();
                    if (stack.getItem() == QUEST_BOOK) {
                        books.add(drop);
                        kept.add(stack.writeToNBT(new net.minecraft.nbt.NBTTagCompound()).toString());
                    }
                }
                if (!kept.isEmpty() && qs.keepBooks(dying.getUniqueID(), kept)) {
                    event.getDrops().removeAll(books);
                }
            }
            return;
        }
        if (!book.settings.getBool("drop_loot_crates", false) || !(event.getSource().getTrueSource() instanceof EntityPlayerMP)) {
            return;
        }
        String category = !dying.isNonBoss() ? "boss" : dying instanceof net.minecraft.entity.monster.IMob ? "monster" : "passive";
        int noDrop = book.settings.getCompound("loot_crate_no_drop").getInt(category, category.equals("passive") ? 4000 : category.equals("monster") ? 600 : 0);
        java.util.List<com.levviata.reflibquests.model.Definitions.RewardTable> tables = new java.util.ArrayList<>();
        int total = 0;
        for (com.levviata.reflibquests.model.Definitions.RewardTable t : book.tables().values()) {
            int weight = t.raw.getCompound("loot_crate").getCompound("drops").getInt(category, 0);
            if (LootCrates.enabled(t) && weight > 0) {
                tables.add(t);
                total += weight;
            }
        }
        if (total <= 0) {
            return;
        }
        int roll = dying.world.rand.nextInt(total + Math.max(0, noDrop));
        if (roll >= total) {
            return;
        }
        for (com.levviata.reflibquests.model.Definitions.RewardTable t : tables) {
            roll -= t.raw.getCompound("loot_crate").getCompound("drops").getInt(category, 0);
            if (roll < 0) {
                event.getDrops().add(new net.minecraft.entity.item.EntityItem(dying.world, dying.posX, dying.posY, dying.posZ, LootCrates.stackFor(t)));
                return;
            }
        }
    }

    @SubscribeEvent
    public void onRespawn(net.minecraftforge.fml.common.gameevent.PlayerEvent.PlayerRespawnEvent event) {
        QuestServer qs = QuestServer.get();
        if (qs != null && event.player instanceof EntityPlayerMP) {
            qs.deliverHeld((EntityPlayerMP) event.player);
        }
        giveKeptBooks(event.player);
    }

    /**
     * Gives back the Quest Books the player kept through their death. They are taken off the list only after they are in
     * the inventory, so a crash in between gives a book twice rather than none.
     */
    private static void giveKeptBooks(net.minecraft.entity.player.EntityPlayer player) {
        QuestServer qs = QuestServer.get();
        if (qs == null || !(player instanceof EntityPlayerMP) || !qs.hasKeptBooks(player.getUniqueID())) {
            return;
        }
        for (String text : qs.keptBooks(player.getUniqueID())) {
            try {
                net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(net.minecraft.nbt.JsonToNBT.getTagFromJson(text));
                if (!stack.isEmpty() && !player.inventory.addItemStackToInventory(stack)) {
                    player.dropItem(stack, false);
                }
            } catch (net.minecraft.nbt.NBTException | RuntimeException ex) {
                LOGGER.error("A kept Quest Book of {} cannot be read and is skipped: {}", player.getName(), ex.toString());
            }
        }
        qs.clearKeptBooks(player.getUniqueID());
    }

    @SubscribeEvent
    public void onDeath(LivingDeathEvent event) {
        QuestServer qs = QuestServer.get();
        if (qs != null && event.getSource().getTrueSource() instanceof EntityPlayerMP) {
            qs.tracker().onKill((EntityPlayerMP) event.getSource().getTrueSource(), event.getEntityLiving());
        }
    }

    @SubscribeEvent
    public void onRightClickBlock(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        QuestServer qs = QuestServer.get();
        if (qs != null && event.getHand() == net.minecraft.util.EnumHand.MAIN_HAND && event.getEntityPlayer() instanceof EntityPlayerMP) {
            net.minecraft.block.state.IBlockState state = event.getWorld().getBlockState(event.getPos());
            net.minecraft.util.ResourceLocation key = state.getBlock().getRegistryName();
            if (key != null) {
                qs.tracker().onInteract((EntityPlayerMP) event.getEntityPlayer(), false, key.toString(), state.getBlock().getMetaFromState(state),
                        () -> com.levviata.reflibquests.game.TaskTracker.blockEntityData(event.getWorld(), event.getPos()),
                        event.getWorld().getTileEntity(event.getPos()));
            }
        }
    }

    @SubscribeEvent
    public void onEntityInteract(net.minecraftforge.event.entity.player.PlayerInteractEvent.EntityInteract event) {
        QuestServer qs = QuestServer.get();
        if (qs != null && event.getHand() == net.minecraft.util.EnumHand.MAIN_HAND && event.getEntityPlayer() instanceof EntityPlayerMP) {
            net.minecraft.util.ResourceLocation key = net.minecraft.entity.EntityList.getKey(event.getTarget());
            if (key != null) {
                qs.tracker().onInteract((EntityPlayerMP) event.getEntityPlayer(), true, key.toString(), 0,
                        () -> event.getTarget().writeToNBT(new net.minecraft.nbt.NBTTagCompound()), event.getTarget());
            }
        }
    }

    @SubscribeEvent(priority = net.minecraftforge.fml.common.eventhandler.EventPriority.LOWEST)
    public void onFished(net.minecraftforge.event.entity.player.ItemFishedEvent event) {
        if (event.getEntityPlayer() instanceof EntityPlayerMP) {
            com.levviata.reflibquests.game.FishingStats.record((EntityPlayerMP) event.getEntityPlayer(), event.getDrops());
        }
    }

    @SubscribeEvent
    public void onCrafted(net.minecraftforge.fml.common.gameevent.PlayerEvent.ItemCraftedEvent event) {
        QuestServer qs = QuestServer.get();
        if (qs != null && event.player instanceof EntityPlayerMP) {
            qs.tracker().onCraft((EntityPlayerMP) event.player, event.crafting);
        }
    }

    @SubscribeEvent
    public void onAdvancement(AdvancementEvent event) {
        QuestServer qs = QuestServer.get();
        if (qs != null && event.getEntityPlayer() instanceof EntityPlayerMP) {
            qs.tracker().onAdvancement((EntityPlayerMP) event.getEntityPlayer(), event.getAdvancement().getId());
        }
    }
}

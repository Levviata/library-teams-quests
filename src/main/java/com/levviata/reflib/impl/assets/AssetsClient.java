/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.impl.assets;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IResourcePack;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cleanroommc.assetmover.api.MoveAssetEvent;
import com.levviata.reflib.api.assets.SuppliedAssets;

/**
 * Hands Reflib's declared CurseForge files to AssetMover, and serves what it moved.
 */
@SideOnly(Side.CLIENT)
public final class AssetsClient {

    private static final Logger LOGGER = LogManager.getLogger("reflib/assets");
    private static final String PACK_FOLDER = "assetmover";

    private AssetsClient() {}

    /** Registers the listener AssetMover needs before construction ends, and the pack that adds lang files and aliases. */
    @SuppressWarnings("unchecked")
    public static void install() {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new AssetsClient());
        List<IResourcePack> packs;
        try {
            packs = (List<IResourcePack>) ReflectionHelper.getPrivateValue(
                    Minecraft.class, Minecraft.getMinecraft(), "defaultResourcePacks", "field_110449_ao");
        } catch (RuntimeException ex) {
            LOGGER.error("Could not install the supplied-assets resource pack", ex);
            return;
        }
        packs.add(new SuppliedAssetsPack());
    }

    @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
    public void onMoveAssets(MoveAssetEvent.Client event) {
        for (SuppliedAssets.Requirement r : SuppliedAssets.requirements()) {
            event.getAssetMover()
                    .fromModSite(com.cleanroommc.assetmover.api.ModSite.CURSEFORGE, r.curseProject(), r.curseFile())
                    .move(r.paths());
        }
    }

    /**
     * Re-reads what AssetMover has put in its folder. AssetMover moves when its own pack is first asked for its
     * domains, which happens before this pack is asked because it comes earlier in the list.
     * The folder is {@code <game dir>/assetmover}; the pack FML maps to the mod id is the mod's jar, not that folder.
     */
    static void syncWithAssetMover() {
        Path root = Minecraft.getMinecraft().gameDir.toPath().resolve(PACK_FOLDER);
        if (!Files.isDirectory(root)) {
            LOGGER.warn("AssetMover's folder {} does not exist (yet)", root);
            root = null;
        }
        SuppliedAssets.refresh(root);
    }
}

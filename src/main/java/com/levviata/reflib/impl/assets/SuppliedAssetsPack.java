/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.impl.assets;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.client.resources.data.MetadataSerializer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.levviata.reflib.api.assets.SuppliedAssets;

/**
 * Serves what AssetMover moved, with Reflib's aliases and {@code .lang} files made from the modern {@code .json} ones.
 * AssetMover's own pack already serves the raw files; this one adds the two things it cannot.
 */
@SideOnly(Side.CLIENT)
public final class SuppliedAssetsPack implements IResourcePack {

    @Override
    public InputStream getInputStream(ResourceLocation location) throws IOException {
        String domain = location.getNamespace();
        String path = location.getPath();
        byte[] data = SuppliedAssets.read(domain, path);
        if (data == null && path.toLowerCase().endsWith(".lang")) {
            byte[] json = SuppliedAssets.read(domain, path.substring(0, path.length() - 5) + ".json");
            if (json != null) {
                data = LangJson.toLang(json);
            }
        }
        if (data == null) {
            throw new FileNotFoundException(location.toString());
        }
        return new ByteArrayInputStream(data);
    }

    @Override
    public boolean resourceExists(ResourceLocation location) {
        String domain = location.getNamespace();
        String path = location.getPath();
        return SuppliedAssets.has(domain, path)
                || path.toLowerCase().endsWith(".lang")
                && SuppliedAssets.has(domain, path.substring(0, path.length() - 5) + ".json");
    }

    @Override
    public Set<String> getResourceDomains() {
        // AssetMover moves on its pack's first domain query, so ask it first, then see what arrived
        AssetsClient.syncWithAssetMover();
        return SuppliedAssets.domains();
    }

    @Override
    public <T extends IMetadataSection> T getPackMetadata(MetadataSerializer serializer, String section) {
        return null;
    }

    @Override
    public BufferedImage getPackImage() throws IOException {
        throw new FileNotFoundException("pack.png");
    }

    @Override
    public String getPackName() {
        return "ReflibSupplied";
    }
}

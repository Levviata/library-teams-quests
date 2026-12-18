/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.core;

import java.io.File;
import java.util.List;
import java.util.Map;

import net.minecraftforge.fml.relauncher.CoreModManager;
import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Referred Quests carries Reference Library and Referred Teams inside its own jar. Players who still have the
 * standalone jars would get Forge's duplicate mods screen, since the same mod ids would load twice, so this makes
 * the game skip the standalone jars and use the copies in this jar.
 */
@IFMLLoadingPlugin.Name("ReflibQuestsCore")
@IFMLLoadingPlugin.MCVersion("1.12.2")
@IFMLLoadingPlugin.TransformerExclusions("com.levviata.reflibquests.core")
public class StandaloneJarGuard implements IFMLLoadingPlugin {

    private static final Logger LOGGER = LogManager.getLogger("reflibquests/core");

    @Override
    public String[] getASMTransformerClass() {
        return new String[0];
    }

    @Override
    public String getModContainerClass() {
        return null;
    }

    @Override
    public String getSetupClass() {
        return null;
    }

    @Override
    public void injectData(Map<String, Object> data) {
        if (!(data.get("mcLocation") instanceof File gameDir)) {
            return;
        }
        File own = data.get("coremodLocation") instanceof File f ? f : null;
        List<String> ignored = CoreModManager.getIgnoredMods();
        for (String name : StandaloneJars.find(gameDir, own)) {
            if (!ignored.contains(name)) {
                ignored.add(name);
            }
            LOGGER.info("Referred Quests includes the mod in {}, so that jar is skipped. You can delete it.", name);
        }
    }

    @Override
    public String getAccessTransformerClass() {
        return null;
    }
}

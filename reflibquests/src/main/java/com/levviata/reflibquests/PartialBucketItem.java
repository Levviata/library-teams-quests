/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraftforge.common.ForgeModContainer;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.fluids.capability.templates.FluidHandlerItemStack;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * What is left of a bucket after part of it was handed in. It holds its fluid in Forge's standard "Fluid" tag, so tanks
 * and fluid tasks can drain it. It cannot be placed: a source block made from part of a bucket would create fluid.
 */
public final class PartialBucketItem extends Item {

    public PartialBucketItem() {
        setRegistryName(ReflibQuestsMod.ID, "partial_bucket");
        setTranslationKey(ReflibQuestsMod.ID + ".partial_bucket");
        setMaxStackSize(1);
    }

    /** Whether this is a bucket that may be turned into a partly filled one. */
    public static boolean isBucket(ItemStack stack) {
        Item item = stack.getItem();
        return item == Items.WATER_BUCKET || item == Items.LAVA_BUCKET || item == ForgeModContainer.getInstance().universalBucket;
    }

    public static ItemStack of(FluidStack fluid) {
        ItemStack stack = new ItemStack(ReflibQuestsMod.PARTIAL_BUCKET);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag(FluidHandlerItemStack.FLUID_NBT_KEY, fluid.writeToNBT(new NBTTagCompound()));
        stack.setTagCompound(tag);
        return stack;
    }

    @Override
    public ICapabilityProvider initCapabilities(ItemStack stack, @Nullable NBTTagCompound nbt) {
        return new FluidHandlerItemStack.SwapEmpty(stack, new ItemStack(Items.BUCKET), Fluid.BUCKET_VOLUME) {
            @Override
            public boolean canFillFluidType(FluidStack fluid) {
                return false;
            }
        };
    }

    @Override
    public String getItemStackDisplayName(ItemStack stack) {
        FluidStack fluid = FluidUtil.getFluidContained(stack);
        String name = fluid == null ? "" : fluid.getLocalizedName();
        return net.minecraft.util.text.translation.I18n.translateToLocalFormatted(getTranslationKey() + ".name", name).trim();
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, @Nullable World world, List<String> tooltip, ITooltipFlag flag) {
        FluidStack fluid = FluidUtil.getFluidContained(stack);
        if (fluid != null) {
            tooltip.add("mB: " + fluid.amount + " / " + Fluid.BUCKET_VOLUME);
        }
    }
}

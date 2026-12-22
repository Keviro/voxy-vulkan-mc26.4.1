package me.cortex.voxy.client.mixin.minecraft.vulkan;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.renderpearl.backend.vulkan.VulkanFeatureSets;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import com.mojang.renderpearl.backend.vulkan.init.VulkanFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.HashSet;
import java.util.Set;

import static com.mojang.renderpearl.backend.vulkan.VulkanFeatureSets.VK10_FEATURES_STRUCT;
import static com.mojang.renderpearl.backend.vulkan.VulkanFeatureSets.VK12_FEATURES_STRUCT;

@Mixin(value = VulkanFeatureSets.class, remap = false)
public class MixinVulkanFeatureSets {
    @ModifyReturnValue(method = "requiredFeatureSets", at = @At("RETURN"))
    private static Set<FeatureSet> voxy$requireFeatures(Set<FeatureSet> original) {
        var sets = new HashSet<>(original);
        sets.add(new FeatureSet("Voxy", Set.of(), Set.of(
                new VulkanFeature(VK12_FEATURES_STRUCT, "drawIndirectCount"),
                new VulkanFeature(VK10_FEATURES_STRUCT, "vertexPipelineStoresAndAtomics"),
                new VulkanFeature(VK10_FEATURES_STRUCT, "fragmentStoresAndAtomics"),
                new VulkanFeature(VK10_FEATURES_STRUCT, "independentBlend"))));
        return sets;
    }
}

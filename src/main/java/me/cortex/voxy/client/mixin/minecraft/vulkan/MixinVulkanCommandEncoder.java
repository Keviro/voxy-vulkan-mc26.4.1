package me.cortex.voxy.client.mixin.minecraft.vulkan;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import me.cortex.voxy.client.core.vk.VulkanGL;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = VulkanCommandEncoder.class, remap = false)
public class MixinVulkanCommandEncoder {
    @Inject(method = "submit", at = @At("HEAD"))
    private void voxy$flushCommands(CallbackInfo ci) {
        if (RenderSystem.tryGetDevice() != null) {
            VulkanGL.flush();
        }
    }

    @Inject(method = "destroy", at = @At("HEAD"))
    private void voxy$close(CallbackInfo ci) {
        if (RenderSystem.tryGetDevice() != null) {
            VulkanGL.close();
        }
    }
}

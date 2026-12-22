package me.cortex.voxy.client.mixin.minecraft.vulkan;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import me.cortex.voxy.client.core.IVoxyRenderSystemHolder;
import me.cortex.voxy.client.core.VoxyRenderSystem;
import me.cortex.voxy.client.core.util.GlDeviceUtil;
import me.cortex.voxy.client.core.vk.VulkanGL;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;
import java.util.OptionalDouble;

@Mixin(value = LevelRenderer.class, priority = 1500)
public abstract class MixinVulkanLevelRenderer {
    @Shadow @Final private LevelTargetBundle targets;

    @WrapOperation(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;executeClassicTransparency(Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender$ImprovedFogTextures;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Lcom/mojang/renderpearl/api/commands/RenderPass;Z)V"))
    private void voxy$renderBeforeClassicTransparency(LevelRenderer instance, ChunkSectionsToRender sections, ChunkSectionsToRender.ImprovedFogTextures fog, FeatureRenderDispatcher.PreparedFrame frame, RenderPass pass, boolean hasWaterMask, Operation<Void> original) {
        var renderer = IVoxyRenderSystemHolder.getNullable();
        if (renderer == null || renderer.deferredViewport == null) {
            original.call(instance, sections, fog, frame, pass, hasWaterMask);
            return;
        }
        pass.close();
        this.voxy$render(renderer);
        var main = this.targets.main.get();
        try (var next = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Main after voxy", RenderPassLayouts.COLOR_DEPTH, main.getColorTextureView(), Optional.empty(), main.getDepthTextureView(), OptionalDouble.empty())) {
            RenderSystem.bindDefaultUniforms(next);
            next.setUniform("WaterMaskSampler", this.targets.waterMask.get().getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            original.call(instance, sections, fog, frame, next, hasWaterMask);
        }
    }

    @Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;executeOit(Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Z)V"))
    private void voxy$renderBeforeOit(CallbackInfo ci) {
        var renderer = IVoxyRenderSystemHolder.getNullable();
        if (renderer != null && renderer.deferredViewport != null) {
            this.voxy$render(renderer);
        }
    }

    @Unique
    private void voxy$render(VoxyRenderSystem renderer) {
        var viewport = renderer.deferredViewport;
        renderer.deferredViewport = null;
        var main = this.targets.main.get();
        renderer.renderOpaque(viewport, GlDeviceUtil.glId(main.getDepthTextureView()), GlDeviceUtil.glId(main.getColorTextureView()));
        VulkanGL.flush();
    }
}

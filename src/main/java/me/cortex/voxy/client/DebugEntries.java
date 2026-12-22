package me.cortex.voxy.client;

import me.cortex.voxy.client.core.IVoxyRenderSystemHolder;
import me.cortex.voxy.client.core.util.GPUTiming;
import me.cortex.voxy.commonImpl.VoxyCommon;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.components.debug.DebugGroup;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

public class DebugEntries {
    public static final DebugGroup VOXY_GROUP = DebugGroup.Builder.titled("Voxy").build();
    public static final DebugGroup RENDER_GROUP = DebugGroup.Builder.titled("Voxy Renderer").build();

    public static final ResourceKey<DebugScreenEntry> VERSION = key("version");
    public static final ResourceKey<DebugScreenEntry> DEBUG = key("debug");
    public static final ResourceKey<DebugScreenEntry> GPU_DEBUG = key("gpu_debug");

    private static ResourceKey<DebugScreenEntry> key(String name) {
        return ResourceKey.create(ClientRegistries.DEBUG_SCREEN_ENTRY, Identifier.fromNamespaceAndPath("voxy", name));
    }

    public static void init() {
        Registry.register(BuiltInClientRegistries.DEBUG_SCREEN_ENTRY, VERSION, new DebugScreenEntry() {
            @Override
            public void display(DebugScreenDisplayer lines, @Nullable Level level, @Nullable LevelChunk levelChunk, @Nullable LevelChunk levelChunk2) {
                if (!VoxyCommon.isAvailable()) {
                    addVersion(lines, ChatFormatting.RED);//Voxy installed, not avalible
                    return;
                }
                var instance = VoxyCommon.getInstance();
                if (instance == null) {
                    addVersion(lines, ChatFormatting.YELLOW);//Voxy avalible, no instance active
                    return;
                }
                //Voxy instance active
                addVersion(lines, IVoxyRenderSystemHolder.getNullable()==null?ChatFormatting.DARK_GREEN:ChatFormatting.GREEN);
            }
        });

        Registry.register(BuiltInClientRegistries.DEBUG_SCREEN_ENTRY, DEBUG, new VoxyDebugScreenEntry());

        Registry.register(BuiltInClientRegistries.DEBUG_SCREEN_ENTRY, GPU_DEBUG, new DebugScreenEntry() {
            @Override
            public void display(DebugScreenDisplayer debugScreenDisplayer, @Nullable Level level, @Nullable LevelChunk levelChunk, @Nullable LevelChunk levelChunk2) {

            }
        });
    }

    private static void addVersion(DebugScreenDisplayer lines, ChatFormatting colour) {
        lines.addFactToGroup(VOXY_GROUP, "Version", fact->fact.value(colour + VoxyCommon.MOD_VERSION));
    }

    private static boolean previousGpuDebugEnabled = false;
    public static void onRebuild(Map<ResourceKey<DebugScreenEntry>, DebugScreenEntryStatus> allStatuses, List<ResourceKey<DebugScreenEntry>> enabled) {
        var entry = allStatuses.getOrDefault(GPU_DEBUG, DebugScreenEntryStatus.NEVER);
        if ((entry!=DebugScreenEntryStatus.NEVER)!=previousGpuDebugEnabled) {
            previousGpuDebugEnabled ^= true;

            GPUTiming.INSTANCE.setEnabled(previousGpuDebugEnabled);
            RenderStatistics.enabled = previousGpuDebugEnabled;
            var renderer = Minecraft.getInstance().levelExtractor;
            if (renderer!=null)renderer.allChanged();
        }
    }
}

package me.cortex.voxy.commonImpl.mixin.minecraft;

import me.cortex.voxy.commonImpl.IWorldGetIdentifier;
import me.cortex.voxy.commonImpl.WorldIdentifier;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Level.class)
public abstract class MixinWorld implements IWorldGetIdentifier {
    @Shadow @Final private ResourceKey<Level> dimension;
    @Shadow @Final private Holder<DimensionType> dimensionTypeRegistration;

    @Shadow public abstract MinecraftServer getServer();

    @Unique
    private volatile WorldIdentifier identifier;

    @Override
    public WorldIdentifier voxy$getIdentifier() {
        if (this.identifier == null && this.dimension != null && this.getServer() != null) {
            this.identifier = new WorldIdentifier(this.dimension, WorldIdentifier.getBiomeSeed(this.getServer()), this.dimensionTypeRegistration == null?null:this.dimensionTypeRegistration.unwrapKey().orElse(null));
        }
        return this.identifier;
    }

    @Override
    public void voxy$setIdentifier(WorldIdentifier identifier) {
        this.identifier = identifier;
    }
}

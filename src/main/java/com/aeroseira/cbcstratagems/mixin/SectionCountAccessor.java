package com.aeroseira.cbcstratagems.mixin;

import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelChunkSection.class)
public interface SectionCountAccessor {
    @Accessor("nonEmptyBlockCount")
    short cbcStratagems$nonEmptyBlockCount();
}

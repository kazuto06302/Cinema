package net.kztmc.mc.cinema.mixin.entity;

import com.google.common.cache.LoadingCache;
import com.mojang.authlib.GameProfile;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.players.ProfileResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Failed lookups are cached for more than 10 minutes, so SkinResolver removes them before a retry */
@Mixin(ProfileResolver.Cached.class)
public interface ProfileResolverCacheAccessor {
    @Accessor("profileCacheByName")
    LoadingCache<String, Optional<GameProfile>> cinema$byName();

    @Accessor("profileCacheById")
    LoadingCache<UUID, Optional<GameProfile>> cinema$byId();
}

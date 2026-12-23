package net.kztmc.mc.cinema.mixin.entity;

import com.google.common.cache.LoadingCache;
import com.mojang.authlib.GameProfile;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.players.ProfileResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** プロフィールの記憶。失敗(空)も10分以上覚えているので、やり直す前に、失敗の分だけ消すために使う(SkinResolver)。 */
@Mixin(ProfileResolver.Cached.class)
public interface ProfileResolverCacheAccessor {
    @Accessor("profileCacheByName")
    LoadingCache<String, Optional<GameProfile>> cinema$byName();

    @Accessor("profileCacheById")
    LoadingCache<UUID, Optional<GameProfile>> cinema$byId();
}

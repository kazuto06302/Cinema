package net.kztmc.mc.cinema.npc;

import com.mojang.authlib.GameProfile;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.mixin.entity.ProfileResolverCacheAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.entity.player.PlayerSkin;

/** Loads skins by user name, once per name. Failures are retried after a while. */
public final class SkinResolver {
    private SkinResolver() {}

    /** Includes the first try */
    private static final int MAX_ATTEMPTS = 4;
    /** Seconds before each retry */
    private static final long[] RETRY_SECONDS = {10, 30, 60};
    /** How long to wait before checking that the real skin arrived */
    private static final long VERIFY_SECONDS = 12;

    /** One request at a time, to stay below the rate limit */
    private static final ScheduledExecutorService EXECUTOR = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Cinema-SkinResolver");
        t.setDaemon(true);
        return t;
    });

    private static final class Entry {
        final String name;
        final UUID fallbackId;
        volatile Supplier<PlayerSkin> skin;   // Null until it is known
        volatile GameProfile profile;
        volatile int attempts;                // Only written on the EXECUTOR thread
        volatile boolean gaveUp;

        Entry(String name) {
            this.name = name;
            this.fallbackId = UUID.nameUUIDFromBytes(("cinema:" + name.toLowerCase(Locale.ROOT))
                    .getBytes(StandardCharsets.UTF_8));
        }
    }

    private static final Map<String, Entry> CACHE = new ConcurrentHashMap<>();

    /** Returns a default skin until the real one has loaded, and always for a blank name */
    public static Supplier<PlayerSkin> forName(String name) {
        if (name == null || name.isBlank()) {
            return () -> DefaultPlayerSkin.get(new UUID(0L, 0L));
        }
        Entry entry = CACHE.computeIfAbsent(name.toLowerCase(Locale.ROOT), k -> {
            Entry e = new Entry(name);
            EXECUTOR.execute(() -> attempt(e));
            return e;
        });
        PlayerSkin fallback = DefaultPlayerSkin.get(entry.fallbackId);
        return () -> {
            Supplier<PlayerSkin> s = entry.skin;
            return s != null ? s.get() : fallback;
        };
    }

    /** Tries skins again that were given up on. Called on entering a world */
    public static void retryAll() {
        EXECUTOR.execute(() -> {
            for (Entry e : CACHE.values()) {
                if (!e.gaveUp) continue;
                e.gaveUp = false;
                e.attempts = 0;
                EXECUTOR.execute(() -> attempt(e));
            }
        });
    }

    // ---- Progress, render thread only ----

    /** waiting: failed, and waiting for the retry */
    public record Progress(int done, int total, String current, boolean waiting) {}

    private static final long SHOW_AFTER_MS = 700;   // Not shown if it finishes quickly
    private static int settledBefore;    // Already finished before this round
    private static long pendingSince;

    /** Null if nothing is loading */
    public static Progress progress() {
        int all = 0, settled = 0;
        Entry current = null;
        for (Entry e : CACHE.values()) {
            all++;
            if (e.skin != null || e.gaveUp) settled++;
            else if (current == null || e.attempts > current.attempts) current = e;
        }
        if (current == null) {
            settledBefore = settled;
            pendingSince = 0;
            return null;
        }
        long now = System.currentTimeMillis();
        if (pendingSince == 0) pendingSince = now;
        settledBefore = Math.min(settledBefore, settled);
        if (now - pendingSince < SHOW_AFTER_MS) return null;
        return new Progress(settled - settledBefore, all - settledBefore, current.name, current.attempts > 1);
    }

    // ---- Loading, on the EXECUTOR thread ----

    private static void attempt(Entry e) {
        e.attempts++;
        Dev.log("Skin", "requesting {} (attempt {}/{})", e.name, e.attempts, MAX_ATTEMPTS);
        Minecraft mc = Minecraft.getInstance();
        try {
            var resolver = mc.services().profileResolver();
            if ((Object) resolver instanceof ProfileResolverCacheAccessor cache) {
                // A cached failure would be returned without a request, so remove those
                cache.cinema$byName().asMap().values().removeIf(Optional::isEmpty);
                cache.cinema$byId().asMap().values().removeIf(Optional::isEmpty);
            }
            Optional<GameProfile> found = resolver.fetchByName(e.name);
            if (found.isEmpty()) {
                retryLater(e, "profile not found");
                return;
            }
            GameProfile resolved = found.get();
            e.profile = resolved;
            // Skins must be registered on the render thread
            mc.execute(() -> {
                e.skin = mc.getSkinManager().createLookup(resolved, false);
                EXECUTOR.schedule(() -> verify(e), VERIFY_SECONDS, TimeUnit.SECONDS);
            });
        } catch (Throwable t) {
            retryLater(e, t.toString());
        }
    }

    /** A skin that is still the default one means that loading failed, so try again */
    private static void verify(Entry e) {
        Supplier<PlayerSkin> skin = e.skin;
        GameProfile profile = e.profile;
        if (skin == null || profile == null) return;
        if (!skin.get().equals(DefaultPlayerSkin.get(profile))) {
            Dev.log("Skin", "{} arrived", e.name);
            return;
        }
        retryLater(e, "skin did not arrive (still the default skin)");
    }

    private static void retryLater(Entry e, String reason) {
        if (e.attempts >= MAX_ATTEMPTS) {
            e.gaveUp = true;
            Cinema.LOGGER.warn("[Cinema] gave up the skin of {} after {} attempts: {}", e.name, e.attempts, reason);
            return;
        }
        long wait = RETRY_SECONDS[Math.min(e.attempts - 1, RETRY_SECONDS.length - 1)];
        Dev.log("Skin", "skin of {} is not ready ({}). retrying in {}s ({}/{})",
                e.name, reason, wait, e.attempts, MAX_ATTEMPTS);
        EXECUTOR.schedule(() -> attempt(e), wait, TimeUnit.SECONDS);
    }
}
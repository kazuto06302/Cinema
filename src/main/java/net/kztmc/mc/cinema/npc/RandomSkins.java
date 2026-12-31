package net.kztmc.mc.cinema.npc;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.CinemaLinks;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.mixin.entity.ProfileResolverCacheAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.server.players.NameAndId;

/**
 * Finds random skins by looking up numeric names from 100 to 10000.
 * Names are looked up 10 at a time. The skins of existing players are then checked in parallel, skipping players without a skin
 * or with a default one.
 */
public final class RandomSkins {
    private RandomSkins() {}

    private static final int MIN = 100;   // Names shorter than 3 characters cannot be created any more
    private static final int MAX = 10_000;
    private static final URI LOOKUP = URI.create("https://api.minecraftservices.com/minecraft/profile/lookup/bulk/byname");
    private static final int LOOKUP_SIZE = 10;         // The most names one request can have
    private static final long LOOKUP_INTERVAL = 250;   // Between lookups, in ms
    private static final int PARALLEL = 4;             // Skins checked at the same time
    /** Give up on everything after this many failures in a row */
    private static final int MAX_FAILS = 5;
    /** Give up on a player after this many failures, for example if the skin image no longer exists */
    private static final int MAX_TRIES = 3;

    /** One request. Cancel it when it is no longer needed */
    public static final class Search {
        private final Consumer<String> done;
        private volatile boolean cancelled;

        private Search(Consumer<String> done) {
            this.done = done;
        }

        public void cancel() {
            cancelled = true;
        }
    }

    /** waiting: held back by a rate limit or similar, ended: just finished, failed: gave up */
    public record Progress(int done, int total, String last, boolean waiting, boolean ended, boolean failed) {}

    private static final long LINGER_MS = 1500;   // Stay visible for a moment after finishing
    private static volatile Progress shown;
    private static volatile long endedAt;

    /** Null if nothing is being searched. Can be called from any thread */
    public static Progress progress() {
        Progress p = shown;
        return p == null || p.ended() && System.currentTimeMillis() - endedAt > LINGER_MS ? null : p;
    }

    /** tries: failed checks so far */
    private record Candidate(String name, UUID id, int tries) {}

    private enum Result { OK, NO_SKIN, FAILED }

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static final ScheduledExecutorService EXECUTOR =
            Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "Cinema-RandomSkins"));
    private static final ExecutorService WORKERS =
            Executors.newFixedThreadPool(PARALLEL, r -> daemon(r, "Cinema-RandomSkins-Worker"));

    // Everything below is only touched on the EXECUTOR thread
    private static final Deque<Search> QUEUE = new ArrayDeque<>();
    private static final Deque<Candidate> STOCK = new ArrayDeque<>();     // Names that exist, with their skins not checked yet
    private static final Deque<String> READY = new ArrayDeque<>();        // Checked names that are left over
    private static final Set<Integer> TRIED = new HashSet<>();            // Numbers already drawn
    private static boolean scheduled;
    private static int active;
    private static int fails;
    private static long waitUntil;     // No requests before this System.nanoTime
    // Counting starts over once nobody is waiting
    private static int allCount;
    private static int doneCount;
    private static String last = "";
    private static boolean gaveUp;

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    /** Calls done on the render thread, with null if it failed */
    public static Search find(Consumer<String> done) {
        Search search = new Search(done);
        EXECUTOR.execute(() -> {
            if (QUEUE.isEmpty()) {
                allCount = 0;
                doneCount = 0;
                last = "";
                gaveUp = false;
            }
            allCount++;
            QUEUE.add(search);
            step();
        });
        return search;
    }

    private static void step() {
        int before = QUEUE.size();
        QUEUE.removeIf(s -> s.cancelled);
        allCount -= before - QUEUE.size();
        while (!READY.isEmpty() && !QUEUE.isEmpty()) {
            last = READY.poll();
            doneCount++;
            deliver(QUEUE.poll(), last);
        }
        publish();
        advance();
        publish();
    }

    private static void publish() {
        boolean ended = QUEUE.isEmpty();
        Progress old = shown;
        if (ended && old != null && !old.ended()) endedAt = System.currentTimeMillis();
        boolean waiting = !ended && fails > 0 && System.nanoTime() < waitUntil;
        shown = allCount <= 0 ? null : new Progress(doneCount, allCount, last, waiting, ended, gaveUp);
    }

    private static void advance() {

        while (active < PARALLEL && QUEUE.size() > active) {
            long wait = waitUntil - System.nanoTime();
            if (STOCK.isEmpty()) {
                if (wait <= 0) {
                    lookup();
                    continue;
                }
            } else if (wait <= 0 || fails == 0) {   // Check known names even while waiting for the next lookup
                Candidate c = STOCK.poll();
                active++;
                WORKERS.execute(() -> {
                    Result result = check(c);
                    EXECUTOR.execute(() -> checked(c, result));
                });
                continue;
            }
            if (!scheduled) {
                scheduled = true;
                EXECUTOR.schedule(() -> {
                    scheduled = false;
                    step();
                }, wait / 1_000_000 + 1, TimeUnit.MILLISECONDS);
            }
            return;
        }
    }

    /** Looks up 10 numbers and keeps the names that exist */
    private static void lookup() {
        if (TRIED.size() > (MAX - MIN) / 2) TRIED.clear();
        List<String> names = new ArrayList<>();
        while (names.size() < LOOKUP_SIZE) {
            int number = ThreadLocalRandom.current().nextInt(MIN, MAX + 1);
            if (TRIED.add(number)) names.add(String.valueOf(number));
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(LOOKUP).timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "Cinema/" + CinemaLinks.VERSION)
                    .POST(HttpRequest.BodyPublishers.ofString(new Gson().toJson(names))).build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                failed("HTTP " + response.statusCode());
                return;
            }
            List<Candidate> found = new ArrayList<>();
            for (JsonElement e : new Gson().fromJson(response.body(), JsonArray.class)) {
                JsonObject o = e.getAsJsonObject();
                String id = o.get("id").getAsString().replace("-", "");
                found.add(new Candidate(o.get("name").getAsString(),
                        new UUID(Long.parseUnsignedLong(id.substring(0, 16), 16), Long.parseUnsignedLong(id.substring(16), 16)), 0));
            }
            Collections.shuffle(found);   // The order of the reply could be biased
            STOCK.addAll(found);
            Dev.log("Skin", "random lookup: {} of {} names exist", found.size(), names.size());
            fails = 0;
            waitUntil = System.nanoTime() + LOOKUP_INTERVAL * 1_000_000;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            failed(e.toString());
        }
    }

    /** Runs on a WORKERS thread. The game caches the profile, so showing it later needs no request */
    private static Result check(Candidate c) {
        try {
            var services = Minecraft.getInstance().services();
            services.nameToIdCache().add(new NameAndId(c.id(), c.name()));
            var resolver = services.profileResolver();
            Optional<GameProfile> profile = resolver.fetchById(c.id());
            if (profile.isEmpty()) {   // Failures are cached too, so remove them
                if ((Object) resolver instanceof ProfileResolverCacheAccessor cache) cache.cinema$byId().invalidate(c.id());
                return Result.FAILED;
            }
            var packed = services.sessionService().getPackedTextures(profile.get());
            var skin = packed == null ? null : services.sessionService().unpackTextures(packed).skin();
            return skin == null || DefaultSkins.isDefault(skin.getUrl()) ? Result.NO_SKIN : Result.OK;
        } catch (IOException | RuntimeException e) {
            return Result.FAILED;
        }
    }

    private static void checked(Candidate c, Result result) {
        active--;
        Dev.log("Skin", "random candidate {}: {} ({} waiting)", c.name(), result, QUEUE.size());
        if (result == Result.FAILED) {
            // Maybe just busy, so try again later
            if (c.tries() + 1 < MAX_TRIES) STOCK.addLast(new Candidate(c.name(), c.id(), c.tries() + 1));
            // Checks that failed at the same time count as one failure
            if (fails == 0 || System.nanoTime() >= waitUntil) failed("could not read the skin of " + c.name());
        } else {
            if (System.nanoTime() >= waitUntil) fails = 0;
            if (result == Result.OK) READY.add(c.name());
        }
        step();
    }

    /** Waits 1, 2, 4... seconds, and gives up after too many in a row */
    private static void failed(String reason) {
        fails++;
        Dev.log("Skin", "random skin request failed ({} in a row): {}", fails, reason);
        waitUntil = System.nanoTime() + (1000L << Math.min(fails - 1, 4)) * 1_000_000;
        if (fails < MAX_FAILS) return;
        Cinema.LOGGER.warn("[Cinema] could not find a random skin: {}", reason);
        fails = 0;
        waitUntil = System.nanoTime() + 2_000_000_000L;   // Do not wait long the next time
        gaveUp = true;
        List<Search> waiting = List.copyOf(QUEUE);
        QUEUE.clear();
        for (Search s : waiting) deliver(s, null);
    }

    private static void deliver(Search search, String name) {
        Minecraft.getInstance().execute(() -> {
            if (!search.cancelled) search.done.accept(name);
        });
    }
}

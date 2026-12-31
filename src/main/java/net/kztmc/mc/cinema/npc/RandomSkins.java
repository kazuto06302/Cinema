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
import net.kztmc.mc.cinema.mixin.entity.ProfileResolverCacheAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.server.players.NameAndId;

/**
 * ランダムなスキン: 数字だけのMCID(100〜10000)を引いて、そのプレイヤーのスキンを使う。
 * 名前は10件まとめて調べて、いる人だけを候補に残す(いない数字は、その場で捨てて引き直しになる)。
 * 候補のスキンは、何人分か同時に調べて、スキンを設定していない人と、標準スキン(スティーブなど)の人を外す。
 */
public final class RandomSkins {
    private RandomSkins() {}

    private static final int MIN = 100;   // 3文字より短い名前は、いまは作れない
    private static final int MAX = 10_000;
    private static final URI LOOKUP = URI.create("https://api.minecraftservices.com/minecraft/profile/lookup/bulk/byname");
    private static final int LOOKUP_SIZE = 10;         // 1回に調べられる名前の上限
    private static final long LOOKUP_INTERVAL = 250;   // 名前を調べる間隔(ミリ秒)
    private static final int PARALLEL = 4;             // スキンを同時に調べる人数
    /** 続けてこの回数、通信に失敗したら、待っているものも全部やめる */
    private static final int MAX_FAILS = 5;
    /** 同じ人でこの回数失敗したら、その人をあきらめる(スキンの画像が消えている人などを、ずっと調べ直さないように) */
    private static final int MAX_TRIES = 3;

    /** 探している1人分。いらなくなったら cancel する */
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

    /** 右下に出す進み具合。waiting: 回数制限などで待っている / ended: 終わった直後 / failed: 見つけられずに、やめた */
    public record Progress(int done, int total, String last, boolean waiting, boolean ended, boolean failed) {}

    private static final long LINGER_MS = 1500;   // 終わってからも、少しの間は出しておく
    private static volatile Progress shown;
    private static volatile long endedAt;

    /** 進み具合。探していなければ null(どのスレッドからでもよい) */
    public static Progress progress() {
        Progress p = shown;
        return p == null || p.ended() && System.currentTimeMillis() - endedAt > LINGER_MS ? null : p;
    }

    /** tries: スキンを調べて、失敗した回数 */
    private record Candidate(String name, UUID id, int tries) {}

    private enum Result { OK, NO_SKIN, FAILED }

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static final ScheduledExecutorService EXECUTOR =
            Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "Cinema-RandomSkins"));
    private static final ExecutorService WORKERS =
            Executors.newFixedThreadPool(PARALLEL, r -> daemon(r, "Cinema-RandomSkins-Worker"));

    // ここから下は、EXECUTOR のスレッドだけで触る
    private static final Deque<Search> QUEUE = new ArrayDeque<>();        // 待っている人
    private static final Deque<Candidate> STOCK = new ArrayDeque<>();     // いると分かった名前(スキンはまだ調べていない)
    private static final Deque<String> READY = new ArrayDeque<>();        // 使えると分かって、余っている名前
    private static final Set<Integer> TRIED = new HashSet<>();            // 一度引いた数字
    private static boolean scheduled;
    private static int active;         // いま、スキンを調べている人数
    private static int fails;          // 続けて通信に失敗した回数
    private static long waitUntil;     // この時刻までは、通信しない(System.nanoTime)
    // 進み具合。待っている人がいなくなったら、次に頼まれたときに数え直す
    private static int allCount;
    private static int doneCount;
    private static String last = "";
    private static boolean gaveUp;

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    /** 1人探す。見つかったら、描画スレッドで done に名前を渡す。通信できなければ null */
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

    /** 待っている人の分だけ、名前とスキンを調べ始める */
    private static void advance() {

        while (active < PARALLEL && QUEUE.size() > active) {
            long wait = waitUntil - System.nanoTime();
            if (STOCK.isEmpty()) {
                if (wait <= 0) {
                    lookup();
                    continue;
                }
            } else if (wait <= 0 || fails == 0) {   // 名前を調べる間隔を待つ間も、候補があればスキンを調べる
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

    /** 数字を10個引いて、いる人だけを候補に足す */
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
            Collections.shuffle(found);   // 返ってくる順に、かたよりがあるかもしれないので混ぜる
            STOCK.addAll(found);
            fails = 0;
            waitUntil = System.nanoTime() + LOOKUP_INTERVAL * 1_000_000;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            failed(e.toString());
        }
    }

    /** その人のスキンを調べる(WORKERS のスレッド)。調べた結果はゲームも覚えるので、表示のときは通信しない */
    private static Result check(Candidate c) {
        try {
            var services = Minecraft.getInstance().services();
            services.nameToIdCache().add(new NameAndId(c.id(), c.name()));
            var resolver = services.profileResolver();
            Optional<GameProfile> profile = resolver.fetchById(c.id());
            if (profile.isEmpty()) {   // 失敗も覚えられてしまうので、忘れさせる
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
        if (result == Result.FAILED) {
            // 混んでいるだけかもしれないので、あとでもう一度
            if (c.tries() + 1 < MAX_TRIES) STOCK.addLast(new Candidate(c.name(), c.id(), c.tries() + 1));
            // 同時に調べていた分がまとめて失敗しても、1回と数える
            if (fails == 0 || System.nanoTime() >= waitUntil) failed("could not read the skin of " + c.name());
        } else {
            if (System.nanoTime() >= waitUntil) fails = 0;
            if (result == Result.OK) READY.add(c.name());
        }
        step();
    }

    /** 通信の失敗(回数制限など): 1秒・2秒・4秒…と、間を空ける。続いたら、待っているものをあきらめる */
    private static void failed(String reason) {
        fails++;
        waitUntil = System.nanoTime() + (1000L << Math.min(fails - 1, 4)) * 1_000_000;
        if (fails < MAX_FAILS) return;
        Cinema.LOGGER.warn("[Cinema] could not find a random skin: {}", reason);
        fails = 0;
        waitUntil = System.nanoTime() + 2_000_000_000L;   // 次に頼まれたときは、長く待たせない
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

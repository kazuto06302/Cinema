// Cinema の利用データを受け取って、D1 に貯める Worker。
//   POST /v1/launch  Mod から { id, mod } を受け取る(国と時刻は、ここで付ける)
//   GET  /           集計を見るページ(STATS_KEY を入れると表示)
//   GET  /v1/stats   集計(JSON)。Authorization: Bearer <STATS_KEY> が必要
// IPアドレスは保存しない(連続送信を止める判定にだけ使う)。
import PAGE from "./page.js";

const KEEP_DAYS = 365;   // これより古い記録は消す。変えるときは、利用規約の「5. 通信とデータ」も直す
const RECENT = 200;      // 一覧に出す件数(新しい順)
const MAX_BODY = 512;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const VERSION = /^[0-9A-Za-z.+_-]{1,40}$/;
const JST = 9;

const nowMinute = () => Math.floor(Date.now() / 60_000);
const reply = (status, text = "") => new Response(text || null, { status, headers: { "cache-control": "no-store" } });

export default {
  async fetch(request, env) {
    const { pathname, searchParams } = new URL(request.url);
    try {
      if (pathname === "/v1/launch") return request.method === "POST" ? await launch(request, env) : reply(405);
      if (request.method !== "GET") return reply(405);
      if (pathname === "/v1/stats") return await stats(request, env, searchParams);
      if (pathname === "/") return page();
      return reply(404);
    } catch (e) {
      console.error(e);
      return reply(500);
    }
  },

  async scheduled(event, env) {
    await env.DB.prepare("DELETE FROM launches WHERE minute < ?").bind(nowMinute() - KEEP_DAYS * 1440).run();
  },
};

async function launch(request, env) {
  const { success } = await env.LIMITER.limit({ key: request.headers.get("cf-connecting-ip") ?? "none" });
  if (!success) return reply(429);

  if (Number(request.headers.get("content-length") ?? 0) > MAX_BODY) return reply(413);
  const text = await request.text();
  if (text.length > MAX_BODY) return reply(413);
  let data;
  try {
    data = JSON.parse(text);
  } catch {
    return reply(400);
  }
  const { id, mod } = data ?? {};
  if (![id, mod].every((v) => typeof v === "string") || !UUID.test(id) || !VERSION.test(mod)) {
    return reply(400);
  }
  const code = request.cf?.country;
  const country = typeof code === "string" && /^[A-Z0-9]{2}$/.test(code) ? code : "XX";
  await env.DB.prepare(
    "INSERT INTO launches (minute, uuid, mod_version, country) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING",
  ).bind(nowMinute(), id, mod, country).run();
  return reply(204);
}

async function stats(request, env, params) {
  if (!env.STATS_KEY) return reply(503, "STATS_KEY is not set");
  const given = (request.headers.get("authorization") ?? "").replace(/^Bearer /, "");
  if (!(await same(given, env.STATS_KEY))) return reply(401);

  const days = Math.min(KEEP_DAYS, Math.max(1, Math.trunc(Number(params.get("days"))) || 30));
  // 今日(日本時間)を含めた days 日分。日の途中からではなく、0時から数える
  const from = (Math.floor((nowMinute() + JST * 60) / 1440) - days + 1) * 1440 - JST * 60;
  const by = (column) => env.DB.prepare(
    `SELECT ${column} AS name, COUNT(DISTINCT uuid) AS users, COUNT(*) AS launches
     FROM launches WHERE minute >= ? GROUP BY name ORDER BY users DESC, name`).bind(from);
  const [total, day, hour, mod, country, recent] = await env.DB.batch([
    env.DB.prepare("SELECT COUNT(DISTINCT uuid) AS users, COUNT(*) AS launches FROM launches WHERE minute >= ?").bind(from),
    env.DB.prepare(
      `SELECT date((minute + ${JST * 60}) * 60, 'unixepoch') AS name, COUNT(DISTINCT uuid) AS users, COUNT(*) AS launches
       FROM launches WHERE minute >= ? GROUP BY name ORDER BY name DESC`).bind(from),
    env.DB.prepare(
      `SELECT (minute / 60 + ${JST}) % 24 AS name, COUNT(DISTINCT uuid) AS users, COUNT(*) AS launches
       FROM launches WHERE minute >= ? GROUP BY name ORDER BY name`).bind(from),
    by("mod_version"),
    by("country"),
    env.DB.prepare(
      `SELECT datetime((minute + ${JST * 60}) * 60, 'unixepoch') AS time, uuid, mod_version AS mod, country
       FROM launches WHERE minute >= ? ORDER BY minute DESC, uuid LIMIT ${RECENT}`).bind(from),
  ]);
  return Response.json({
    days,
    total: total.results[0],
    day: day.results,
    hour: hour.results,
    mod: mod.results,
    country: country.results,
    recent: recent.results,
  }, { headers: { "cache-control": "no-store" } });
}

// 合言葉の比較。かかる時間から中身を推測されないように、ハッシュ同士を最後まで比べる
async function same(a, b) {
  const hash = async (s) => new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s)));
  const [x, y] = await Promise.all([hash(a), hash(b)]);
  let diff = 0;
  for (let i = 0; i < x.length; i++) diff |= x[i] ^ y[i];
  return diff === 0;
}

function page() {
  return new Response(PAGE, {
    headers: {
      "content-type": "text/html; charset=utf-8",
      "cache-control": "no-store",
      "x-robots-tag": "noindex",
      "referrer-policy": "no-referrer",
      "content-security-policy": "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
    },
  });
}

// 集計を見るページ。合言葉(STATS_KEY)は、このタブの中にだけ覚えておく
export default `<!doctype html>
<html lang="ja"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>Cinema 利用データ</title>
<style>
:root{--bg:#f7f7f8;--card:#fff;--line:#e3e5e8;--grid:#eceef0;--text:#1d2026;--sub:#5c6370;--blue:#2a78d6;--soft:#e8f1fc;--accent:#f6821f}
*{box-sizing:border-box}[hidden]{display:none!important}
body{margin:0;font:14px/1.6 system-ui,"Hiragino Sans","Yu Gothic UI",Meiryo,sans-serif;background:var(--bg);color:var(--text)}
header{position:sticky;top:0;z-index:2;height:52px;display:flex;align-items:center;gap:10px;padding:0 20px;background:var(--card);border-bottom:1px solid var(--line)}
header b{font-size:15px}header i{width:10px;height:10px;border-radius:3px;background:var(--accent)}
header .seg{margin-left:auto}
button,input{font:inherit;color:inherit;background:var(--card);border:1px solid #cfd3d9;border-radius:6px;padding:6px 12px}
button{cursor:pointer}button:hover{background:#f1f2f4}
button.main{background:#1d5fb8;border-color:#1d5fb8;color:#fff}button.main:hover{background:#174e99}
:focus-visible{outline:2px solid var(--blue);outline-offset:2px}
#login{max-width:360px;margin:12vh auto 0;padding:24px;display:grid;gap:12px}
#login h1{font-size:18px;margin:0}#login p{margin:0;color:var(--sub)}
.msg{color:#b42318}
#app{display:grid;grid-template-columns:200px minmax(0,1fr);max-width:1320px;margin:0 auto}
nav{position:sticky;top:52px;align-self:start;height:calc(100vh - 52px);padding:20px 12px;border-right:1px solid var(--line);display:grid;gap:2px;align-content:start}
nav a{padding:6px 10px;border-radius:6px;color:var(--text);text-decoration:none}nav a:hover{background:#eceef0}
main{padding:24px;display:grid;gap:16px;min-width:0}
.head{display:flex;flex-wrap:wrap;align-items:center;gap:12px}.head h1{font-size:22px;margin:0;margin-right:auto}
.seg{display:inline-flex;border:1px solid #cfd3d9;border-radius:6px;overflow:hidden;background:var(--card)}
.seg button{border:0;border-radius:0;border-left:1px solid var(--line)}.seg button:first-child{border-left:0}
.seg button:focus-visible{outline-offset:-2px}
.seg button[aria-pressed=true]{background:var(--soft);color:#174e99;font-weight:600}
.card{background:var(--card);border:1px solid var(--line);border-radius:8px;padding:16px;min-width:0;scroll-margin-top:68px}
.card h2{font-size:15px;margin:0}.card small{color:var(--sub);font-size:12px}
.title{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:8px;margin-bottom:12px}
.kpi{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:16px}
.kpi div{color:var(--sub);font-size:13px}.kpi strong{display:block;color:var(--text);font-size:26px;line-height:1.4;font-weight:600;overflow-wrap:anywhere}.kpi .long{font-size:18px;line-height:36px}
@media(max-width:1100px){.kpi .long{line-height:1.5}}
.two{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:16px}
.plot{position:relative;height:220px}.plot svg{display:block;width:100%;height:100%}
.plot text{font-size:12px;fill:var(--sub)}
.tip{position:absolute;pointer-events:none;background:var(--card);border:1px solid var(--line);border-radius:6px;box-shadow:0 4px 12px #0002;padding:6px 10px;font-size:12px;white-space:nowrap;top:4px}
.tip b{display:block}
.rank{display:grid;gap:12px;margin:0;padding:0;list-style:none}
.rank li{display:grid;grid-template-columns:minmax(0,1fr) auto;gap:2px 12px}.rank span{color:var(--sub);font-variant-numeric:tabular-nums}
.rank u{grid-column:1/-1;height:6px;border-radius:3px;background:var(--soft)}.rank u::before{content:"";display:block;height:100%;width:var(--w);border-radius:3px;background:var(--blue)}
.scroll{overflow-x:auto;margin:0 -16px}
table{width:100%;border-collapse:collapse;white-space:nowrap}
th{font-weight:600;font-size:12px;color:var(--sub);background:var(--bg);border-block:1px solid var(--line)}
th,td{text-align:left;padding:8px 16px}td{border-bottom:1px solid var(--grid);font-variant-numeric:tabular-nums}tbody tr:hover{background:#f7f9fc}
.id{font-family:ui-monospace,Consolas,monospace;font-size:13px}
#more{margin-top:12px}.none{color:var(--sub);margin:0}
@media(max-width:860px){#app{grid-template-columns:minmax(0,1fr)}nav{display:none}main{padding:16px}.kpi{grid-template-columns:repeat(2,minmax(0,1fr))}.two{grid-template-columns:minmax(0,1fr)}}
</style></head><body>
<header><i></i><b>Cinema</b><div class="seg" id="lang" role="group" aria-label="Language"><button data-v="ja" lang="ja">日本語</button><button data-v="en" lang="en">English</button></div><button id="out" data-t="out" hidden></button></header>
<form id="login" class="card"><h1 data-t="title"></h1><p data-t="ask"></p>
<input id="key" type="password" autocomplete="off" aria-label="STATS_KEY"><button class="main" data-t="show"></button><span class="msg" role="alert"></span></form>
<div id="app" hidden>
<nav><a href="#top" data-t="overview"></a><a href="#trend" data-t="trend"></a><a href="#split" data-t="split"></a><a href="#hours" data-t="hours"></a><a href="#list" data-t="list"></a></nav>
<main>
<div class="head" id="top"><h1 data-t="title"></h1><span class="msg" role="alert"></span>
<div class="seg" id="days" role="group"><button data-v="7"></button><button data-v="30"></button><button data-v="90"></button><button data-v="365"></button></div>
<button id="reload" data-t="reload"></button></div>
<div class="kpi" id="kpi"></div>
<section class="card" id="trend"><div class="title"><h2><span data-t="trend"></span> <small data-t="jst"></small></h2>
<div class="seg" id="metric" role="group"><button data-v="users" data-t="users"></button><button data-v="launches" data-t="launches"></button></div></div><div class="plot" id="day"></div></section>
<div class="two" id="split"><section class="card"><div class="title"><h2 data-t="mod"></h2><small data-t="both"></small></div><ul class="rank" id="mod"></ul></section>
<section class="card"><div class="title"><h2 data-t="country"></h2><small data-t="both"></small></div><ul class="rank" id="country"></ul></section></div>
<section class="card" id="hours"><div class="title"><h2><span data-t="byHour"></span> <small data-t="jst"></small></h2></div><div class="plot" id="hour"></div></section>
<section class="card" id="list"><div class="title"><h2><span data-t="list"></span> <small id="count"></small></h2></div>
<div class="scroll"><table><thead><tr><th data-t="time"></th><th>UUID</th><th data-t="mod"></th><th data-t="country"></th></tr></thead><tbody id="rows"></tbody></table></div><button id="more" data-t="more"></button></section>
</main></div>
<script>
const $ = (id) => document.getElementById(id);
const el = (tag, text, cls) => { const e = document.createElement(tag); if (text !== undefined) e.textContent = text; if (cls) e.className = cls; return e; };
const num = (n) => n.toLocaleString(lang);
// 画面の文言。項目を足すときは、両方に足す
const TEXT = {
  ja: {
    page: "Cinema 利用データ", title: "利用データ", ask: "STATS_KEY を入れてください", show: "表示", out: "ログアウト", reload: "更新",
    overview: "概要", trend: "日ごとの推移", split: "内訳", hours: "時間帯", list: "起動の一覧", byHour: "時間帯ごとの起動",
    users: "利用者", launches: "起動", both: "利用者 / 起動", mod: "Modのバージョン", country: "国", jst: "日本時間", time: "時刻(日本時間)",
    topMod: "一番多いバージョン", topCountry: "一番多い国", more: "もっと見る", none: "まだ記録がありません", unknown: "不明",
    offline: "つながりません", badKey: "STATS_KEY が違います", error: "エラー ",
    days: (n) => n + "日", count: (n) => n + "件", latest: (n) => "最新" + n + "件", hour: (n) => n + "時", hourFull: (n) => n + "時台",
    tip: (u, l) => "利用者 " + u + " / 起動 " + l,
  },
  en: {
    page: "Cinema usage data", title: "Usage data", ask: "Enter your STATS_KEY", show: "View", out: "Log out", reload: "Refresh",
    overview: "Overview", trend: "Daily trend", split: "Breakdown", hours: "Time of day", list: "Launches", byHour: "Launches by hour",
    users: "Users", launches: "Launches", both: "Users / Launches", mod: "Mod version", country: "Country", jst: "Japan time", time: "Time (JST)",
    topMod: "Top version", topCountry: "Top country", more: "Show more", none: "No records yet", unknown: "Unknown",
    offline: "Could not connect", badKey: "Wrong STATS_KEY", error: "Error ",
    days: (n) => n + " days", count: (n) => n + " total", latest: (n) => "latest " + n, hour: (n) => n + ":00", hourFull: (n) => n + ":00–" + n + ":59",
    tip: (u, l) => "Users " + u + " / Launches " + l,
  },
};
let lang = "", t = TEXT.ja, names = null, said = null;
const land = (c) => { if (c === "XX") return t.unknown; if (c === "T1") return "Tor"; try { return names.of(c); } catch { return c; } };
let key = sessionStorage.getItem("key") || "", days = 30, metric = "users", shown = 25, data = null, turn = 0;

// お知らせの文字。言葉を切り替えたら書き直せるように、作り方の方を覚えておく
function say(make) { said = make; for (const e of document.querySelectorAll(".msg")) e.textContent = make ? make() : ""; }

function speak(next) {
  lang = next;
  t = TEXT[lang];
  names = new Intl.DisplayNames([lang], { type: "region", fallback: "code" });
  document.documentElement.lang = lang;
  document.title = t.page;
  for (const e of document.querySelectorAll("[data-t]")) e.textContent = t[e.dataset.t];
  for (const b of $("days").children) b.textContent = t.days(b.dataset.v);
  press("lang", lang);
  say(said);
  if (data) draw();
}
function press(id, v) { for (const b of $(id).children) b.setAttribute("aria-pressed", String(b.dataset.v === String(v))); }
function open(on) { $("login").hidden = on; $("app").hidden = !on; $("out").hidden = !on; }

async function load() {
  const mine = ++turn;
  say(null);
  press("days", days);
  const res = await fetch("/v1/stats?days=" + days, { headers: { authorization: "Bearer " + key } }).catch(() => null);
  const d = res && res.ok ? await res.json().catch(() => null) : null;
  if (mine !== turn) return;   // 後から押した期間の方を出す
  if (!d) {
    if (res && res.status === 401) { sessionStorage.removeItem("key"); open(false); }
    say(() => !res ? t.offline : res.status === 401 ? t.badKey : t.error + res.status);
    return;
  }
  sessionStorage.setItem("key", key);
  data = d;
  shown = 25;
  open(true);
  draw();
}

function draw() {
  const sum = data.total, first = data.mod[0], place = data.country[0];
  $("kpi").replaceChildren(...[[t.users, num(sum.users)], [t.launches, num(sum.launches)],
    [t.topMod, first ? first.name : "-"], [t.topCountry, place ? land(place.name) : "-"]].map(([k, v]) => {
    const c = el("div", k, "card"); c.append(el("strong", v, v.length > 10 ? "long" : "")); return c;
  }));
  rank("mod", (n) => n);
  rank("country", land);
  rows();
  plots();
}

function rank(id, name) {
  const max = Math.max(1, ...data[id].map((r) => r.users));
  $(id).replaceChildren(...(data[id].length ? data[id].map((r) => {
    const li = el("li"), bar = el("u");
    bar.style.setProperty("--w", r.users / max * 100 + "%");
    li.append(el("b", name(r.name)), el("span", num(r.users) + " / " + num(r.launches)), bar);
    return li;
  }) : [el("li", t.none, "none")]));
}

function rows() {
  const all = data.recent;
  $("count").textContent = all.length < data.total.launches ? t.latest(num(all.length)) : t.count(num(all.length));
  $("rows").replaceChildren(...all.slice(0, shown).map((r) => {
    const tr = el("tr");
    tr.append(el("td", r.time.slice(0, 16)), el("td", r.uuid, "id"), el("td", r.mod), el("td", land(r.country)));
    return tr;
  }));
  $("more").hidden = shown >= all.length;
}

function plots() {
  press("metric", metric);
  const found = new Map(data.day.map((r) => [r.name, r]));
  const today = Math.floor((Date.now() + 9 * 3600000) / 86400000), list = [];
  for (let i = data.days - 1; i >= 0; i--) {   // 起動のなかった日も、0として出す
    const name = new Date((today - i) * 86400000).toISOString().slice(0, 10);
    list.push(found.get(name) || { name, users: 0, launches: 0 });
  }
  plot("day", list, metric, (r) => r.name.slice(5).replace("-", "/"), (r) => r.name.replaceAll("-", "/"), true);
  const hours = new Map(data.hour.map((r) => [r.name, r]));
  plot("hour", Array.from({ length: 24 }, (_, i) => hours.get(i) || { name: i, users: 0, launches: 0 }), "launches",
    (r) => t.hour(r.name), (r) => t.hourFull(r.name), false);
}

// 1種類の数のグラフ。line: 折れ線 / それ以外: 棒
function plot(id, list, by, label, full, line) {
  const box = $(id), W = box.clientWidth, H = box.clientHeight;
  if (!W) return;
  const svg = (tag, at, text) => {
    const e = document.createElementNS("http://www.w3.org/2000/svg", tag);
    for (const k in at) e.setAttribute(k, at[k]);
    if (text !== undefined) e.textContent = text;
    return e;
  };
  const top = Math.max(1, ...list.map((r) => r[by]));
  const mag = 10 ** Math.floor(Math.log10(top / 4 || 1));
  const step = Math.max(1, [1, 2, 5, 10].map((m) => m * mag).find((s) => s * 4 >= top));
  const max = Math.ceil(top / step) * step;
  const L = 16 + num(max).length * 7, R = 12, T = 10, B = 26, w = (W - L - R) / list.length;
  const x = (i) => L + w * (i + 0.5), y = (v) => T + (H - T - B) * (1 - v / max);
  const root = svg("svg", { role: "img", "aria-label": box.closest("section").querySelector("h2").textContent });
  for (let v = 0; v <= max; v += step) {
    root.append(svg("line", { x1: L, x2: W - R, y1: y(v), y2: y(v), stroke: v ? "#eceef0" : "#c3c7ce" }),
      svg("text", { x: L - 8, y: y(v) + 4, "text-anchor": "end" }, num(v)));
  }
  const every = Math.ceil(list.length / Math.max(2, Math.floor((W - L) / 64)));
  list.forEach((r, i) => { if ((list.length - 1 - i) % every === 0) root.append(svg("text", { x: x(i), y: H - 6, "text-anchor": i === list.length - 1 ? "end" : "middle", dx: i === list.length - 1 ? Math.min(12, w / 2 + R) : 0 }, label(r))); });
  const mark = line ? svg("line", { y1: T, y2: H - B, stroke: "#9aa1ac" }) : svg("rect", { y: T, width: w, height: H - T - B, fill: "#1d2026", opacity: 0.05 });
  const dot = svg("circle", { r: 4.5, fill: "#2a78d6", stroke: "#fff", "stroke-width": 2 });
  mark.style.display = dot.style.display = "none";
  root.append(mark);
  if (line) {
    const path = list.map((r, i) => (i ? "L" : "M") + x(i) + " " + y(r[by])).join("");
    root.append(svg("path", { d: path + "L" + x(list.length - 1) + " " + y(0) + "L" + x(0) + " " + y(0) + "Z", fill: "#2a78d6", opacity: 0.1 }),
      svg("path", { d: path, fill: "none", stroke: "#2a78d6", "stroke-width": 2, "stroke-linejoin": "round" }), dot);
  } else {
    const bw = Math.min(24, Math.max(2, w - 2));
    list.forEach((r, i) => {
      const h = y(0) - y(r[by]), c = Math.min(4, bw / 2, h);
      if (h > 0) root.append(svg("path", { fill: "#2a78d6", d: "M" + (x(i) - bw / 2) + " " + y(0) + "v" + (c - h) + "q0 " + -c + " " + c + " " + -c + "h" + (bw - 2 * c) + "q" + c + " 0 " + c + " " + c + "v" + (h - c) + "z" }));
    });
  }
  const tip = el("div", undefined, "tip");
  tip.hidden = true;
  root.addEventListener("pointermove", (e) => {
    const i = Math.min(list.length - 1, Math.max(0, Math.floor((e.clientX - box.getBoundingClientRect().left - L) / w))), r = list[i];
    if (line) { mark.setAttribute("x1", x(i)); mark.setAttribute("x2", x(i)); dot.setAttribute("cx", x(i)); dot.setAttribute("cy", y(r[by])); } else mark.setAttribute("x", x(i) - w / 2);
    mark.style.display = dot.style.display = "";
    tip.replaceChildren(el("b", full(r)), t.tip(num(r.users), num(r.launches)));
    tip.hidden = false;
    const left = x(i) + 12;
    tip.style.left = (left + tip.offsetWidth > W ? x(i) - 12 - tip.offsetWidth : left) + "px";
  });
  root.addEventListener("pointerleave", () => { tip.hidden = true; mark.style.display = dot.style.display = "none"; });
  box.replaceChildren(root, tip);
}

$("login").addEventListener("submit", (e) => { e.preventDefault(); key = $("key").value.trim(); $("key").value = ""; if (key) load(); });
$("out").addEventListener("click", () => { turn++; key = ""; sessionStorage.removeItem("key"); data = null; say(null); open(false); });
$("days").addEventListener("click", (e) => { if (e.target.dataset.v) { days = Number(e.target.dataset.v); load(); } });
$("metric").addEventListener("click", (e) => { if (e.target.dataset.v) { metric = e.target.dataset.v; plots(); } });
$("reload").addEventListener("click", load);
$("more").addEventListener("click", () => { shown += 50; rows(); });
addEventListener("resize", () => { if (data) plots(); });
$("lang").addEventListener("click", (e) => {
  if (!e.target.dataset.v) return;
  try { localStorage.setItem("lang", e.target.dataset.v); } catch {}
  speak(e.target.dataset.v);
});
let saved = null;
try { saved = localStorage.getItem("lang"); } catch {}
speak(TEXT[saved] ? saved : navigator.language.startsWith("ja") ? "ja" : "en");
if (key) load();
</script></body></html>`;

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
header button{margin-left:auto}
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
<header><i></i><b>Cinema</b><button id="out" hidden>ログアウト</button></header>
<form id="login" class="card"><h1>利用データ</h1><p>STATS_KEY を入れてください</p>
<input id="key" type="password" autocomplete="off" aria-label="STATS_KEY"><button class="main">表示</button><span class="msg" role="alert"></span></form>
<div id="app" hidden>
<nav aria-label="ページ内"><a href="#top">概要</a><a href="#trend">日ごとの推移</a><a href="#split">内訳</a><a href="#hours">時間帯</a><a href="#list">起動の一覧</a></nav>
<main>
<div class="head" id="top"><h1>利用データ</h1><span class="msg" role="alert"></span>
<div class="seg" id="days" role="group" aria-label="期間"><button data-v="7">7日</button><button data-v="30">30日</button><button data-v="90">90日</button><button data-v="365">365日</button></div>
<button id="reload">更新</button></div>
<div class="kpi" id="kpi"></div>
<section class="card" id="trend"><div class="title"><h2>日ごとの推移 <small>日本時間</small></h2>
<div class="seg" id="metric" role="group" aria-label="表示する数"><button data-v="users">利用者</button><button data-v="launches">起動</button></div></div><div class="plot" id="day"></div></section>
<div class="two" id="split"><section class="card"><div class="title"><h2>Modのバージョン</h2><small>利用者 / 起動</small></div><ul class="rank" id="mod"></ul></section>
<section class="card"><div class="title"><h2>国</h2><small>利用者 / 起動</small></div><ul class="rank" id="country"></ul></section></div>
<section class="card" id="hours"><div class="title"><h2>時間帯ごとの起動 <small>日本時間</small></h2></div><div class="plot" id="hour"></div></section>
<section class="card" id="list"><div class="title"><h2>起動の一覧 <small id="count"></small></h2></div>
<div class="scroll"><table><thead><tr><th>時刻(日本時間)</th><th>UUID</th><th>Modのバージョン</th><th>国</th></tr></thead><tbody id="rows"></tbody></table></div><button id="more">もっと見る</button></section>
</main></div>
<script>
const $ = (id) => document.getElementById(id);
const el = (tag, text, cls) => { const e = document.createElement(tag); if (text !== undefined) e.textContent = text; if (cls) e.className = cls; return e; };
const num = (n) => n.toLocaleString("ja-JP");
const names = new Intl.DisplayNames(["ja"], { type: "region", fallback: "code" });
const land = (c) => { if (c === "XX") return "不明"; if (c === "T1") return "Tor"; try { return names.of(c); } catch { return c; } };
let key = sessionStorage.getItem("key") || "", days = 30, metric = "users", shown = 25, data = null, turn = 0;

function say(text) { for (const e of document.querySelectorAll(".msg")) e.textContent = text; }
function press(id, v) { for (const b of $(id).children) b.setAttribute("aria-pressed", String(b.dataset.v === String(v))); }
function open(on) { $("login").hidden = on; $("app").hidden = !on; $("out").hidden = !on; }

async function load() {
  const mine = ++turn;
  say("");
  press("days", days);
  const res = await fetch("/v1/stats?days=" + days, { headers: { authorization: "Bearer " + key } }).catch(() => null);
  const d = res && res.ok ? await res.json().catch(() => null) : null;
  if (mine !== turn) return;   // 後から押した期間の方を出す
  if (!d) {
    if (res && res.status === 401) { sessionStorage.removeItem("key"); open(false); }
    say(!res ? "つながりません" : res.status === 401 ? "STATS_KEY が違います" : "エラー " + res.status);
    return;
  }
  sessionStorage.setItem("key", key);
  data = d;
  shown = 25;
  open(true);
  draw();
}

function draw() {
  const t = data.total, first = data.mod[0], place = data.country[0];
  $("kpi").replaceChildren(...[["利用者", num(t.users)], ["起動", num(t.launches)],
    ["一番多いバージョン", first ? first.name : "-"], ["一番多い国", place ? land(place.name) : "-"]].map(([k, v]) => {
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
  }) : [el("li", "まだ記録がありません", "none")]));
}

function rows() {
  const all = data.recent;
  $("count").textContent = all.length < data.total.launches ? "最新" + num(all.length) + "件" : num(all.length) + "件";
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
    (r) => r.name + "時", (r) => r.name + "時台", false);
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
    tip.replaceChildren(el("b", full(r)), "利用者 " + num(r.users) + " / 起動 " + num(r.launches));
    tip.hidden = false;
    const left = x(i) + 12;
    tip.style.left = (left + tip.offsetWidth > W ? x(i) - 12 - tip.offsetWidth : left) + "px";
  });
  root.addEventListener("pointerleave", () => { tip.hidden = true; mark.style.display = dot.style.display = "none"; });
  box.replaceChildren(root, tip);
}

$("login").addEventListener("submit", (e) => { e.preventDefault(); key = $("key").value.trim(); $("key").value = ""; if (key) load(); });
$("out").addEventListener("click", () => { turn++; key = ""; sessionStorage.removeItem("key"); data = null; say(""); open(false); });
$("days").addEventListener("click", (e) => { if (e.target.dataset.v) { days = Number(e.target.dataset.v); load(); } });
$("metric").addEventListener("click", (e) => { if (e.target.dataset.v) { metric = e.target.dataset.v; plots(); } });
$("reload").addEventListener("click", load);
$("more").addEventListener("click", () => { shown += 50; rows(); });
addEventListener("resize", () => { if (data) plots(); });
if (key) load();
</script></body></html>`;

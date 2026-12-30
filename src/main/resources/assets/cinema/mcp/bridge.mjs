// Cinema と、AIのデスクトップアプリをつなぐ中継(Node.js 18 以上)。Cinema が書き出すので、直しても元に戻る。
// 道具の一覧はここで答え、実行だけをゲームへ渡す。だから、ゲームより先にAIのアプリを起動しても、つながる。
import { readFileSync } from "node:fs";
import { createInterface } from "node:readline";

const SERVER = __SERVER__;
const VERSIONS = ["2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"];

const send = (message) => process.stdout.write(JSON.stringify({ jsonrpc: "2.0", ...message }) + "\n");
const failed = (id, text) => send({ id, result: { content: [{ type: "text", text }], isError: true } });

async function call(message) {
  let response;
  try {
    // ポートと合言葉は、毎回読む(設定で変わっても、起動し直さなくてよい)
    const { port, token } = JSON.parse(readFileSync(new URL("mcp.json", import.meta.url), "utf8"));
    response = await fetch(`http://127.0.0.1:${port}/mcp`, {
      method: "POST",
      headers: { "content-type": "application/json", accept: "application/json, text/event-stream", authorization: `Bearer ${token}` },
      body: JSON.stringify(message),
    });
    const { result, error } = await response.json();
    send(error ? { id: message.id, error } : { id: message.id, result });
  } catch {
    failed(message.id, response
      ? `Cinema refused the request (HTTP ${response.status}).`
      : "Minecraft is not reachable. Ask the user to start the game with Cinema, turn on \"AI access (MCP)\" under Other in Cinema's settings, and join a world.");
  }
}

createInterface({ input: process.stdin }).on("line", (line) => {
  let message;
  try {
    message = JSON.parse(line);
  } catch {
    return;
  }
  const { id, method, params } = message ?? {};
  if (id === undefined || method === undefined) return;   // お知らせ・返事には、答えない
  switch (method) {
    case "initialize":
      send({ id, result: {
        protocolVersion: VERSIONS.includes(params?.protocolVersion) ? params.protocolVersion : VERSIONS[0],
        capabilities: { tools: {} },
        serverInfo: { name: "cinema", version: SERVER.version },
        instructions: SERVER.instructions,
      } });
      break;
    case "ping":
      send({ id, result: {} });
      break;
    case "tools/list":
      send({ id, result: { tools: SERVER.tools } });
      break;
    case "tools/call":
      call(message);
      break;
    default:
      send({ id, error: { code: -32601, message: `Method not found: ${method}` } });
  }
});

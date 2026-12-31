// Connects AI desktop apps to Cinema (Node.js 18 or later). Cinema writes this file, so changes to it are lost.
// Lists the tools itself and only passes calls to the game, so the AI app can be started before the game.
import { readFileSync } from "node:fs";
import { createInterface } from "node:readline";

const SERVER = __SERVER__;
const VERSIONS = ["2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"];

const send = (message) => process.stdout.write(JSON.stringify({ jsonrpc: "2.0", ...message }) + "\n");
const failed = (id, text) => send({ id, result: { content: [{ type: "text", text }], isError: true } });

async function call(message) {
  let response;
  try {
    // Read the port and token every time, so changing them needs no restart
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
  if (id === undefined || method === undefined) return;   // Notifications and replies get no answer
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

"""Calls MCP tools on the sandbox IDE over SSE and prints each result.

Usage: python3 -I smoke/mcp_call.py <port> '[["tool_name", {"arg": "value"}], ...]'
"""
import json
import queue
import sys
import threading
import urllib.request

port, calls = sys.argv[1], json.loads(sys.argv[2])
base = f"http://127.0.0.1:{port}"
events = queue.Queue()


def reader():
    event, data = None, []
    for raw in urllib.request.urlopen(base + "/sse", timeout=60):
        line = raw.decode().rstrip("\r\n")
        if line.startswith("event:"):
            event = line[6:].strip()
        elif line.startswith("data:"):
            data.append(line[5:].strip())
        elif line == "":
            if data:
                events.put((event, "\n".join(data)))
            event, data = None, []


threading.Thread(target=reader, daemon=True).start()
_, endpoint = events.get(timeout=10)
url = endpoint if endpoint.startswith("http") else base + endpoint


def post(msg):
    request = urllib.request.Request(url, json.dumps(msg).encode(), {"Content-Type": "application/json"})
    urllib.request.urlopen(request, timeout=10).read()


def rpc(id_, method, params):
    post({"jsonrpc": "2.0", "id": id_, "method": method, "params": params})
    while True:
        message = json.loads(events.get(timeout=60)[1])
        if message.get("id") == id_:
            return message


rpc(1, "initialize", {"protocolVersion": "2025-03-26", "capabilities": {}, "clientInfo": {"name": "smoke", "version": "0"}})
post({"jsonrpc": "2.0", "method": "notifications/initialized"})
for i, (name, args) in enumerate(calls, start=2):
    result = rpc(i, "tools/call", {"name": name, "arguments": args})
    print(f"--- {name}")
    if "error" in result:
        print("ERROR", result["error"])
        continue
    for content in result["result"].get("content", []):
        print(content.get("text"))
    if result["result"].get("isError"):
        print("(isError)")

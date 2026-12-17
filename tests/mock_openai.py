"""Local-only API fixture used to smoke-test Prompt Notes 2.2.1.

Run from a desktop with Python 3:
  python tests/mock_openai.py

In the Android emulator select Custom API, URL http://10.0.2.2:18765/v1,
and a test-only API key. The fixture never prints or stores request headers
or credentials. Gemini profiles use the same host with the /v1beta prefix.
"""

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json

HOST = "127.0.0.1"
PORT = 18765
MODEL = "mock-native-2.0"
ANTHROPIC_MODEL = "mock-claude"
GEMINI_MODEL = "mock-gemini"


class MockOpenAiHandler(BaseHTTPRequestHandler):
    server_version = "PromptNotesMock/2.2.1"

    def log_message(self, _format, *args):
        # Do not emit HTTP request paths, headers, prompt text, or API credentials.
        return

    def _reply(self, status, data):
        body = json.dumps(data, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(body)

    def _reply_sse(self, events):
        self.server.last_response_events = [name or "data" for name, _data in events]
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream; charset=utf-8")
        self.send_header("Transfer-Encoding", "chunked")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "close")
        self.end_headers()
        for event_name, data in events:
            prefix = f"event: {event_name}\n" if event_name else ""
            payload = "[DONE]" if data == "[DONE]" else json.dumps(data, ensure_ascii=False)
            frame = (prefix + "data: " + payload + "\n\n").encode("utf-8")
            self.wfile.write(f"{len(frame):X}\r\n".encode("ascii"))
            self.wfile.write(frame + b"\r\n")
            self.wfile.flush()
        self.wfile.write(b"0\r\n\r\n")
        self.wfile.flush()
        self.close_connection = True

    def do_GET(self):
        if self.path == "/health":
            self._reply(200, {"status": "ok", "models": [MODEL, ANTHROPIC_MODEL, GEMINI_MODEL]})
            return
        if self.path == "/debug":
            self._reply(200, {
                "last_request": getattr(self.server, "last_request", {}),
                "response_events": getattr(self.server, "last_response_events", []),
            })
            return
        if self.path == "/v1beta/models":
            if not self.headers.get("x-goog-api-key"):
                self._reply(401, {"error": {"message": "Supply a test API key in x-goog-api-key"}})
                return
            self._reply(200, {"models": [{"name": "models/" + GEMINI_MODEL}]})
            return
        if self.path in ("/v1/models", "/models"):
            if self.headers.get("x-api-key"):
                if self.headers.get("anthropic-version") != "2023-06-01":
                    self._reply(400, {"error": {"message": "Anthropic version header is required"}})
                    return
                self._reply(200, {"data": [{"id": ANTHROPIC_MODEL, "type": "model"}]})
                return
            if not self.headers.get("Authorization", "").startswith("Bearer "):
                self._reply(401, {"error": {"message": "Supply a test API key in the app"}})
                return
            self._reply(200, {"object": "list", "data": [
                {"id": MODEL, "object": "model"},
                {"id": "mock-native-responses", "object": "model"},
            ]})
            return
        self._reply(404, {"error": {"message": "Mock route not found"}})

    def do_POST(self):
        chat_path = self.path in ("/v1/chat/completions", "/chat/completions")
        responses_path = self.path in ("/v1/responses", "/responses")
        anthropic_path = self.path in ("/v1/messages", "/messages")
        gemini_prefix = "/v1beta/models/" + GEMINI_MODEL + ":streamGenerateContent"
        gemini_path = self.path.startswith(gemini_prefix)
        if not (chat_path or responses_path or anthropic_path or gemini_path):
            self._reply(404, {"error": {"message": "Mock API route not found"}})
            return

        if chat_path or responses_path:
            authorized = self.headers.get("Authorization", "").startswith("Bearer ")
        elif anthropic_path:
            authorized = bool(self.headers.get("x-api-key")) and self.headers.get("anthropic-version") == "2023-06-01"
        else:
            authorized = bool(self.headers.get("x-goog-api-key"))
        if not authorized:
            self._reply(401, {"error": {"message": "Supply a test API key for the selected protocol"}})
            return

        try:
            size = int(self.headers.get("Content-Length", "0"))
            if size < 1 or size > 256 * 1024:
                self._reply(413, {"error": {"message": "Mock request must be 1–262144 bytes"}})
                return
            request = json.loads(self.rfile.read(size).decode("utf-8"))
            streaming = request.get("stream") is True if chat_path or responses_path or anthropic_path else "alt=sse" in self.path
            protocol = "chat" if chat_path else "responses" if responses_path else "anthropic" if anthropic_path else "gemini"
            self.server.last_request = {
                "protocol": protocol,
                "path": self.path,
                "model": request.get("model"),
                "stream": streaming,
            }
            if not streaming:
                self._reply(400, {"error": {"message": "This fixture only accepts streaming generation requests."}})
                return
            if chat_path and request.get("model") != MODEL:
                self._reply(404, {"error": {"message": f"Select {MODEL} as model"}})
                return
            if responses_path and request.get("model") != "mock-native-responses":
                self._reply(404, {"error": {"message": "Select mock-native-responses as model"}})
                return
            if anthropic_path and request.get("model") != ANTHROPIC_MODEL:
                self._reply(404, {"error": {"message": f"Select {ANTHROPIC_MODEL} as model"}})
                return

            if responses_path:
                user_text = request.get("input", "")
            elif gemini_path:
                content = next((item for item in request.get("contents", []) if item.get("role") == "user"), {})
                user_text = "".join(part.get("text", "") for part in content.get("parts", []))
            else:
                messages = request.get("messages", [])
                user_text = next((item.get("content", "") for item in messages if item.get("role") == "user"), "")
            prompt = (
                "【本地 Mock AI 2.2.1 · 已通过真实 HTTP SSE 接口生成】\n\n"
                "## 改写后的提示词\n"
                f"{user_text}\n\n"
                "## 已验证\n"
                "• 当前已保存配置连接到对应模型和 API 协议\n"
                "• 设备上的 API Key 通过该协议的认证头发送\n"
                "• 服务通过 SSE 返回 Unicode 内容\n"
                "• 结果可复制并保存在本地历史中"
            )
            pieces = [prompt[i:i + 24] for i in range(0, len(prompt), 24)]
            if responses_path:
                events = [("response.created", {"type": "response.created"})]
                events.extend(("response.output_text.delta", {"type": "response.output_text.delta", "delta": piece}) for piece in pieces)
                events.append(("response.completed", {
                    "type": "response.completed",
                    "response": {"id": "mock-stream-response", "status": "completed", "output_text": prompt},
                }))
                self._reply_sse(events)
            elif anthropic_path:
                events = [("message_start", {"type": "message_start"})]
                events.extend(("content_block_delta", {"type": "content_block_delta", "delta": {"type": "text_delta", "text": piece}}) for piece in pieces)
                events.extend([
                    ("message_delta", {"type": "message_delta", "delta": {"stop_reason": "end_turn"}}),
                    ("message_stop", {"type": "message_stop"}),
                ])
                self._reply_sse(events)
            elif gemini_path:
                events = [("", {"candidates": [{"content": {"parts": [{"text": piece}]}}]}) for piece in pieces]
                events.append(("", {"candidates": [{"content": {"parts": []}, "finishReason": "STOP"}]}))
                self._reply_sse(events)
            else:
                events = [("", {"id": "mock-stream-response", "choices": [{"index": 0, "delta": {"content": piece}}]}) for piece in pieces]
                events.append(("", {"id": "mock-stream-response", "choices": [{"index": 0, "delta": {}, "finish_reason": "stop"}]}))
                events.append(("", "[DONE]"))
                self._reply_sse(events)
        except (UnicodeDecodeError, json.JSONDecodeError, ValueError):
            self._reply(400, {"error": {"message": "Mock received invalid JSON"}})
        except (BrokenPipeError, ConnectionResetError):
            return


if __name__ == "__main__":
    with ThreadingHTTPServer((HOST, PORT), MockOpenAiHandler) as server:
        server.daemon_threads = True
        print(f"Prompt Notes local API fixture: http://127.0.0.1:{PORT}/v1")
        print("Test-only service. Stop with Ctrl+C; it uses no external AI service.")
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass

"""Local-only OpenAI-compatible fixture used to smoke-test Prompt Notes 2.1.1.

Run from a desktop with Python 3:
  python tests/mock_openai.py

In the Android emulator select Custom API, URL http://10.0.2.2:18765/v1,
model mock-native-2.0 and any test-only API key; acknowledge HTTP and press
Test API. The fixture never prints or stores request headers or credentials.
"""

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json

HOST = "0.0.0.0"
PORT = 18765
MODEL = "mock-native-2.0"


class MockOpenAiHandler(BaseHTTPRequestHandler):
    server_version = "PromptNotesMock/2.1.1"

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
            self._reply(200, {"status": "ok", "model": MODEL})
            return
        if self.path == "/debug":
            self._reply(200, {
                "last_request": getattr(self.server, "last_request", {}),
                "response_events": getattr(self.server, "last_response_events", []),
            })
            return
        if self.path in ("/v1/models", "/models"):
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
        if not chat_path and not responses_path:
            self._reply(404, {"error": {"message": "Expected /v1/chat/completions or /v1/responses"}})
            return
        if not self.headers.get("Authorization", "").startswith("Bearer "):
            self._reply(401, {"error": {"message": "Supply a test API key in the app"}})
            return
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if size < 1 or size > 256 * 1024:
                self._reply(413, {"error": {"message": "Mock request must be 1–262144 bytes"}})
                return
            request = json.loads(self.rfile.read(size).decode("utf-8"))
            self.server.last_request = {
                "path": self.path,
                "model": request.get("model"),
                "stream": request.get("stream"),
            }
            if request.get("stream") is not True:
                self._reply(400, {"error": {"message": 'This site only accepts streaming requests; please set "stream": true.'}})
                return
            expected_model = "mock-native-responses" if responses_path else MODEL
            if request.get("model") != expected_model:
                self._reply(404, {"error": {"message": f"Select {expected_model} as model"}})
                return
            if responses_path:
                user_text = request.get("input", "")
            else:
                messages = request.get("messages", [])
                user_text = next((item.get("content", "") for item in messages
                                  if item.get("role") == "user"), "")
            prompt = (
                "【本地 Mock AI 2.1.1 · 已通过真实 HTTP SSE 接口生成】\n\n"
                "## 改写后的提示词\n"
                f"{user_text}\n\n"
                "## 已验证\n"
                "• 应用连接了自定义 Base URL 和模型\n"
                "• 使用 Android Keystore 保存并发送了 API Key\n"
                "• 服务通过 SSE 返回 Unicode 内容\n"
                "• 这条结果可复制并保存在本地历史中"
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

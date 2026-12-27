"""Loopback backend for landing/dev.mjs. Never log callback requests."""
from wsgiref.simple_server import make_server, WSGIRequestHandler

from api.index import app


class QuietHandler(WSGIRequestHandler):
    def log_message(self, *args):
        pass


if __name__ == "__main__":
    with make_server("127.0.0.1", 0, app, handler_class=QuietHandler) as server:
        print(server.server_port, flush=True)
        server.serve_forever()

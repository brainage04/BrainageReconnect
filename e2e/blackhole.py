"""Loopback TCP backend that accepts status connections but deliberately never answers them."""
import socket
import threading


class Blackhole:
    def __init__(self, port):
        self.listener = socket.socket()
        self.listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self.listener.bind(("127.0.0.1", port))
        self.listener.listen(128)
        self.listener.settimeout(.1)
        self.stopped = threading.Event()
        self.connections = []
        self.thread = threading.Thread(target=self.accept, daemon=True)
        self.thread.start()

    def accept(self):
        while not self.stopped.is_set():
            try:
                connection, _ = self.listener.accept()
            except socket.timeout:
                continue
            self.connections.append(connection)

    def close(self):
        self.stopped.set()
        self.thread.join()
        self.listener.close()
        for connection in self.connections:
            connection.close()

const http = require('node:http');
const os = require('node:os');
const { WebSocketServer } = require('ws');

const port = Number(process.env.PORT || 8787);
const messages = [];
const clients = new Set();
let androidSelectedMessageId = null;

const server = http.createServer((request, response) => {
  if (request.url === '/health') {
    response.writeHead(200, { 'content-type': 'application/json' });
    response.end(JSON.stringify({ ok: true, messages: messages.length }));
    return;
  }

  response.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
  response.end(`<!doctype html>
<html lang="zh-CN">
  <head>
    <meta charset="utf-8" />
    <title>Notification Backend</title>
    <style>
      body { font-family: Arial, sans-serif; margin: 40px; line-height: 1.6; }
      code { background: #f1f3f5; padding: 2px 6px; border-radius: 4px; }
    </style>
  </head>
  <body>
    <h1>Notification Backend</h1>
    <p>This is the backend server, not the UI.</p>
    <p>Open the Vue frontend at <a href="http://localhost:5173">http://localhost:5173</a>.</p>
    <p>WebSocket endpoint: <code>ws://localhost:${port}/ws</code></p>
  </body>
</html>`);
});

const wss = new WebSocketServer({ server, path: '/ws' });

const send = (socket, payload) => {
  if (socket.readyState === socket.OPEN) {
    socket.send(JSON.stringify(payload));
  }
};

const broadcast = (payload) => {
  for (const client of clients) {
    send(client, payload);
  }
};

const createMessage = (text, sender) => ({
  id: `${Date.now()}-${Math.random().toString(16).slice(2)}`,
  text,
  sender: sender || 'android',
  createdAt: new Date().toISOString(),
});

wss.on('connection', (socket, request) => {
  clients.add(socket);
  const peer = `${request.socket.remoteAddress}:${request.socket.remotePort}`;
  console.log(`[ws] connected ${peer}`);
  send(socket, { type: 'snapshot', messages, androidSelectedMessageId });

  socket.on('message', (data) => {
    let payload;
    try {
      payload = JSON.parse(data.toString());
    } catch {
      payload = { type: 'send', text: data.toString() };
    }

    if (payload.type === 'hello') {
      socket.role = payload.role || 'unknown';
      return;
    }

    if (payload.type === 'select') {
      if (typeof payload.messageId !== 'string' || !payload.messageId) {
        send(socket, { type: 'error', message: 'Expected { type: "select", messageId: "..." }' });
        return;
      }

      androidSelectedMessageId = payload.messageId;
      console.log(`[ws] android selected ${androidSelectedMessageId}`);
      broadcast({ type: 'selection', androidSelectedMessageId });
      return;
    }

    if (payload.type !== 'send' || typeof payload.text !== 'string' || !payload.text.trim()) {
      send(socket, { type: 'error', message: 'Expected { type: "send", text: "..." }' });
      return;
    }

    const message = createMessage(payload.text.trim(), payload.sender);
    messages.push(message);
    if (messages.length > 100) {
      messages.shift();
    }
    console.log(`[ws] message ${message.id}: ${message.text}`);
    broadcast({ type: 'message', message });
  });

  socket.on('close', () => {
    clients.delete(socket);
    console.log(`[ws] closed ${peer}`);
  });
});

server.listen(port, '0.0.0.0', () => {
  const urls = Object.values(os.networkInterfaces())
    .flat()
    .filter((item) => item && item.family === 'IPv4' && !item.internal)
    .map((item) => `ws://${item.address}:${port}/ws`);

  console.log(`[http] listening on http://0.0.0.0:${port}`);
  console.log('[ws] Android physical device URL candidates:');
  for (const url of urls) {
    console.log(`  ${url}`);
  }
  console.log(`[ws] Android emulator URL: ws://10.0.2.2:${port}/ws`);
  console.log(`[web] Vue dev server should use: ws://localhost:${port}/ws`);
});

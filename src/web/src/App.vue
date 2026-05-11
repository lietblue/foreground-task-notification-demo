<script setup>
import { computed, onMounted, ref } from 'vue';

const wsUrl = ref('ws://localhost:8787/ws');
const messageText = ref('');
const status = ref('Disconnected');
const messages = ref([]);
const androidSelectedMessageId = ref(null);
const socket = ref(null);

const selectedMessage = computed(() =>
  messages.value.find((message) => message.id === androidSelectedMessageId.value) || null
);

const newestFirstMessages = computed(() => [...messages.value].reverse());

const parsePayload = (data) => {
  try {
    return JSON.parse(data);
  } catch {
    status.value = 'Ignored invalid backend payload';
    return null;
  }
};

const normalizeMessage = (message) => {
  if (!message || typeof message !== 'object') {
    return null;
  }

  return {
    id: String(message.id || ''),
    text: String(message.text || ''),
    createdAt: message.createdAt || new Date().toISOString(),
  };
};

const normalizeMessages = (value) =>
  Array.isArray(value) ? value.map(normalizeMessage).filter((message) => message && message.id) : [];

const connect = () => {
  if (socket.value) {
    socket.value.close();
  }

  status.value = 'Connecting';
  let ws;
  try {
    ws = new WebSocket(wsUrl.value.trim());
  } catch {
    status.value = 'Invalid WebSocket URL';
    return;
  }
  socket.value = ws;

  ws.addEventListener('open', () => {
    status.value = 'Connected';
    ws.send(JSON.stringify({ type: 'hello', role: 'web' }));
  });

  ws.addEventListener('message', (event) => {
    const payload = parsePayload(event.data);
    if (!payload) {
      return;
    }

    if (payload.type === 'snapshot') {
      messages.value = normalizeMessages(payload.messages);
      androidSelectedMessageId.value = payload.androidSelectedMessageId || null;
    }
    if (payload.type === 'message') {
      const message = normalizeMessage(payload.message);
      if (message && message.id) {
        messages.value = [...messages.value, message];
      }
    }
    if (payload.type === 'selection') {
      androidSelectedMessageId.value = payload.androidSelectedMessageId;
    }
    if (payload.type === 'error') {
      status.value = payload.message;
    }
  });

  ws.addEventListener('close', () => {
    status.value = 'Disconnected';
  });

  ws.addEventListener('error', () => {
    status.value = 'WebSocket error';
  });
};

const sendMessage = () => {
  const text = messageText.value.trim();
  if (!text || !socket.value || socket.value.readyState !== WebSocket.OPEN) {
    return;
  }
  socket.value.send(JSON.stringify({ type: 'send', text, sender: 'web' }));
  messageText.value = '';
};

onMounted(connect);
</script>

<template>
  <main class="page">
    <section class="toolbar">
      <div>
        <h1>Message Console</h1>
        <p>Send messages from the computer. Android receives notifications and reports selection.</p>
      </div>
      <span class="status">{{ status }}</span>
    </section>

    <section class="panel">
      <label>Backend WebSocket</label>
      <div class="row">
        <input v-model="wsUrl" />
        <button type="button" @click="connect">Connect</button>
      </div>
    </section>

    <section class="panel">
      <label>Push message to Android</label>
      <div class="row">
        <input v-model="messageText" placeholder="Type a message" @keyup.enter="sendMessage" />
        <button type="button" @click="sendMessage">Send</button>
      </div>
    </section>

    <section class="selection">
      <strong>Android selected</strong>
      <span v-if="selectedMessage">{{ selectedMessage.text }}</span>
      <span v-else>None</span>
    </section>

    <section class="messages">
      <article
        v-for="message in newestFirstMessages"
        :key="message.id"
        class="message"
        :class="{ selected: message.id === androidSelectedMessageId }"
      >
        <div class="body">{{ message.text }}</div>
        <div class="meta">{{ new Date(message.createdAt).toLocaleString() }} - {{ message.id }}</div>
      </article>
      <p v-if="messages.length === 0" class="empty">No messages yet.</p>
    </section>
  </main>
</template>

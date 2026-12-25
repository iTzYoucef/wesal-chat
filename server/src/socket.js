const { v4: uuidv4 } = require('uuid');
const db = require('./db');
const { verifyToken } = require('./auth');

// Map<userId, Set<socketId>>
const userSockets = new Map();

function getOnlineUserIds() {
  return new Set(userSockets.keys());
}

function addUserSocket(userId, socketId) {
  let set = userSockets.get(userId);
  const wasOffline = !set || set.size === 0;
  if (!set) {
    set = new Set();
    userSockets.set(userId, set);
  }
  set.add(socketId);
  return wasOffline;
}

function removeUserSocket(userId, socketId) {
  const set = userSockets.get(userId);
  if (!set) return false;
  set.delete(socketId);
  if (set.size === 0) {
    userSockets.delete(userId);
    return true;
  }
  return false;
}

function emitToUser(io, userId, event, payload) {
  const set = userSockets.get(userId);
  if (!set) return;
  for (const sid of set) {
    io.to(sid).emit(event, payload);
  }
}

function notifyConversationMembers(io, conversation, event, payloadFn) {
  const onlineIds = getOnlineUserIds();
  for (const memberId of conversation.memberIds) {
    const payload = typeof payloadFn === 'function' ? payloadFn(memberId, onlineIds) : payloadFn;
    emitToUser(io, memberId, event, payload);
  }
}

function setupSocket(io) {
  io.use((socket, next) => {
    try {
      const token =
        socket.handshake.auth?.token ||
        (socket.handshake.headers?.authorization || '').replace(/^Bearer\s+/i, '');
      if (!token) return next(new Error('Unauthorized'));
      const payload = verifyToken(token);
      const user = db.findUserById(payload.sub);
      if (!user) return next(new Error('User not found'));
      socket.userId = user.id;
      socket.userName = user.name;
      return next();
    } catch {
      return next(new Error('Invalid token'));
    }
  });

  io.on('connection', (socket) => {
    const userId = socket.userId;
    const wentOnline = addUserSocket(userId, socket.id);

    // Join all user's conversation rooms
    const userConvs = db.data.conversations.filter((c) => c.memberIds.includes(userId));
    for (const conv of userConvs) {
      socket.join(`conv:${conv.id}`);
    }

    // Mark undelivered messages addressed to this user as delivered
    let deliveredUpdates = [];
    for (const conv of userConvs) {
      const pending = db.data.messages.filter(
        (m) =>
          m.conversationId === conv.id &&
          m.senderId !== userId &&
          !(m.deliveredTo || []).includes(userId)
      );
      if (pending.length > 0) {
        const ids = [];
        for (const m of pending) {
          if (!Array.isArray(m.deliveredTo)) m.deliveredTo = [];
          m.deliveredTo.push(userId);
          ids.push(m.id);
        }
        deliveredUpdates.push({ conv, ids });
      }
    }

    if (deliveredUpdates.length > 0) {
      db.save();
      for (const { conv, ids } of deliveredUpdates) {
        io.to(`conv:${conv.id}`).emit('message:status', {
          conversationId: conv.id,
          messageIds: ids,
          status: 'delivered',
          userId,
        });
      }
    }

    if (wentOnline) {
      io.emit('user:presence', {
        userId,
        online: true,
        lastSeen: Date.now(),
      });
    }

    socket.on('conversation:join', ({ conversationId } = {}) => {
      if (!conversationId) return;
      const conv = db.getConversationById(conversationId);
      if (conv && conv.memberIds.includes(userId)) {
        socket.join(`conv:${conv.id}`);
      }
    });

    socket.on('message:send', (payload = {}, ack) => {
      try {
        const { conversationId, clientTempId, type = 'text', text = '', fileUrl, fileName, fileMime, fileSize } = payload;
        const conv = db.getConversationById(conversationId);
        if (!conv || !conv.memberIds.includes(userId)) {
          if (typeof ack === 'function') ack({ ok: false, error: 'المحادثة غير موجودة' });
          return;
        }

        const trimmedText = String(text || '').trim();
        if (type === 'text' && !trimmedText) {
          if (typeof ack === 'function') ack({ ok: false, error: 'لا يمكن إرسال رسالة فارغة' });
          return;
        }

        const onlineIds = getOnlineUserIds();
        const deliveredTo = [userId];
        for (const memberId of conv.memberIds) {
          if (memberId !== userId && onlineIds.has(memberId)) {
            deliveredTo.push(memberId);
          }
        }

        const message = {
          id: uuidv4(),
          conversationId: conv.id,
          senderId: userId,
          type,
          text: trimmedText,
          fileUrl: fileUrl || null,
          fileName: fileName || null,
          fileMime: fileMime || null,
          fileSize: fileSize || null,
          createdAt: Date.now(),
          deliveredTo,
          readBy: [userId],
        };

        db.data.messages.push(message);
        conv.updatedAt = message.createdAt;
        db.save();

        const formatted = db.formatMessage(message, conv, onlineIds);
        if (clientTempId) {
          formatted.clientTempId = clientTempId;
        }

        // Ensure online members are in room and emit directly to each member for reliability
        notifyConversationMembers(io, conv, 'message:new', () => formatted);
        notifyConversationMembers(io, conv, 'conversation:updated', (memberId, ids) =>
          db.formatConversation(conv, memberId, ids)
        );

        if (typeof ack === 'function') {
          ack({ ok: true, message: formatted });
        }
      } catch (err) {
        console.error('message:send error:', err);
        if (typeof ack === 'function') ack({ ok: false, error: 'حدث خطأ أثناء الإرسال' });
      }
    });

    socket.on('message:read', ({ conversationId } = {}) => {
      if (!conversationId) return;
      const conv = db.getConversationById(conversationId);
      if (!conv || !conv.memberIds.includes(userId)) return;

      const updatedIds = [];
      for (const m of db.data.messages) {
        if (m.conversationId !== conv.id || m.senderId === userId) continue;
        if (!Array.isArray(m.deliveredTo)) m.deliveredTo = [];
        if (!Array.isArray(m.readBy)) m.readBy = [];
        let changed = false;
        if (!m.deliveredTo.includes(userId)) {
          m.deliveredTo.push(userId);
          changed = true;
        }
        if (!m.readBy.includes(userId)) {
          m.readBy.push(userId);
          changed = true;
        }
        if (changed) updatedIds.push(m.id);
      }

      if (updatedIds.length > 0) {
        db.save();
        notifyConversationMembers(io, conv, 'message:status', {
          conversationId: conv.id,
          messageIds: updatedIds,
          status: 'read',
          userId,
        });
        emitToUser(
          io,
          userId,
          'conversation:updated',
          db.formatConversation(conv, userId, getOnlineUserIds())
        );
      }
    });

    socket.on('typing:start', ({ conversationId } = {}) => {
      if (!conversationId) return;
      const conv = db.getConversationById(conversationId);
      if (!conv || !conv.memberIds.includes(userId)) return;
      for (const memberId of conv.memberIds) {
        if (memberId !== userId) {
          emitToUser(io, memberId, 'typing:update', {
            conversationId: conv.id,
            userId,
            userName: socket.userName,
            isTyping: true,
          });
        }
      }
    });

    socket.on('typing:stop', ({ conversationId } = {}) => {
      if (!conversationId) return;
      const conv = db.getConversationById(conversationId);
      if (!conv || !conv.memberIds.includes(userId)) return;
      for (const memberId of conv.memberIds) {
        if (memberId !== userId) {
          emitToUser(io, memberId, 'typing:update', {
            conversationId: conv.id,
            userId,
            userName: socket.userName,
            isTyping: false,
          });
        }
      }
    });

    socket.on('disconnect', () => {
      const wentOffline = removeUserSocket(userId, socket.id);
      if (wentOffline) {
        const user = db.findUserById(userId);
        const lastSeen = Date.now();
        if (user) {
          user.lastSeen = lastSeen;
          db.save();
        }
        io.emit('user:presence', {
          userId,
          online: false,
          lastSeen,
        });
      }
    });
  });
}

module.exports = {
  setupSocket,
  getOnlineUserIds,
  emitToUser,
  notifyConversationMembers,
};

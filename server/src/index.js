require('dotenv').config();
const http = require('http');
const os = require('os');
const express = require('express');
const cors = require('cors');
const bcrypt = require('bcryptjs');
const { v4: uuidv4 } = require('uuid');
const { Server } = require('socket.io');

const db = require('./db');
const { signToken, authMiddleware } = require('./auth');
const { UPLOADS_DIR, upload, isImageMime } = require('./upload');
const {
  setupSocket,
  getOnlineUserIds,
  notifyConversationMembers,
} = require('./socket');

const app = express();
const server = http.createServer(app);
const io = new Server(server, {
  cors: { origin: '*', methods: ['GET', 'POST', 'PUT', 'DELETE'] },
  maxHttpBufferSize: 5e6,
});

app.use(cors());
app.use(express.json({ limit: '5mb' }));
app.use('/uploads', express.static(UPLOADS_DIR));

const AVATAR_PALETTE = [
  '#0F766E',
  '#0284C7',
  '#7C3AED',
  '#DB2777',
  '#D97706',
  '#059669',
  '#4F46E5',
  '#DC2626',
];

function randomColor() {
  return AVATAR_PALETTE[Math.floor(Math.random() * AVATAR_PALETTE.length)];
}

// Health check
app.get('/api/health', (_req, res) => {
  res.json({
    ok: true,
    service: 'wesal-chat-server',
    version: '1.0.0',
    onlineUsers: getOnlineUserIds().size,
    timestamp: Date.now(),
  });
});

// Register
app.post('/api/auth/register', async (req, res) => {
  try {
    const name = String(req.body.name || '').trim();
    const rawUsername = String(req.body.username || '').trim().toLowerCase().replace(/\s+/g, '');
    const email = String(req.body.email || '').trim().toLowerCase();
    const password = String(req.body.password || '');
    const bio = String(req.body.bio || 'مستخدم جديد في وصال').trim();

    if (!name || name.length < 2) {
      return res.status(400).json({ error: 'الاسم يجب أن يتكون من حرفين على الأقل' });
    }
    if (!email || !email.includes('@')) {
      return res.status(400).json({ error: 'يرجى إدخال بريد إلكتروني صحيح' });
    }
    if (!password || password.length < 6) {
      return res.status(400).json({ error: 'كلمة المرور يجب أن تكون 6 أحرف على الأقل' });
    }

    const username = rawUsername || email.split('@')[0].replace(/[^a-z0-9._-]/g, '') || `user${Date.now()}`;

    const existingEmail = db.data.users.find((u) => u.email.toLowerCase() === email);
    if (existingEmail) {
      return res.status(409).json({ error: 'البريد الإلكتروني مستخدم بالفعل' });
    }
    const existingUsername = db.data.users.find((u) => u.username.toLowerCase() === username);
    if (existingUsername) {
      return res.status(409).json({ error: 'اسم المستخدم محجوز، اختر اسماً آخر' });
    }

    const passwordHash = await bcrypt.hash(password, 10);
    const user = {
      id: `u-${uuidv4().slice(0, 8)}`,
      name,
      username,
      email,
      passwordHash,
      bio,
      avatarColor: randomColor(),
      avatarUrl: null,
      lastSeen: Date.now(),
      createdAt: Date.now(),
    };

    db.data.users.push(user);

    // Auto-add new user to the welcome group so they immediately see an active chat
    const welcome = db.getWelcomeGroup();
    if (welcome && !welcome.memberIds.includes(user.id)) {
      welcome.memberIds.push(user.id);
    }

    db.save();

    const token = signToken(user);
    return res.status(201).json({
      token,
      user: db.sanitizeUser(user, getOnlineUserIds()),
    });
  } catch (err) {
    console.error('register error:', err);
    return res.status(500).json({ error: 'تعذر إنشاء الحساب' });
  }
});

// Login
app.post('/api/auth/login', async (req, res) => {
  try {
    const identifier = String(req.body.email || req.body.username || '').trim();
    const password = String(req.body.password || '');

    if (!identifier || !password) {
      return res.status(400).json({ error: 'أدخل البريد الإلكتروني وكلمة المرور' });
    }

    const user = db.findUserByEmailOrUsername(identifier);
    if (!user) {
      return res.status(401).json({ error: 'بيانات الدخول غير صحيحة' });
    }

    const match = await bcrypt.compare(password, user.passwordHash);
    if (!match) {
      return res.status(401).json({ error: 'بيانات الدخول غير صحيحة' });
    }

    user.lastSeen = Date.now();
    db.save();

    const token = signToken(user);
    return res.json({
      token,
      user: db.sanitizeUser(user, getOnlineUserIds()),
    });
  } catch (err) {
    console.error('login error:', err);
    return res.status(500).json({ error: 'تعذر تسجيل الدخول' });
  }
});

// Current user profile
app.get('/api/auth/me', authMiddleware, (req, res) => {
  const user = db.findUserById(req.userId);
  if (!user) return res.status(404).json({ error: 'المستخدم غير موجود' });
  return res.json({ user: db.sanitizeUser(user, getOnlineUserIds()) });
});

// Update profile
app.put('/api/auth/me', authMiddleware, (req, res) => {
  const user = db.findUserById(req.userId);
  if (!user) return res.status(404).json({ error: 'المستخدم غير موجود' });

  const name = req.body.name !== undefined ? String(req.body.name).trim() : user.name;
  const bio = req.body.bio !== undefined ? String(req.body.bio).trim() : user.bio;
  const avatarUrl = req.body.avatarUrl !== undefined ? req.body.avatarUrl : user.avatarUrl;

  if (!name || name.length < 2) {
    return res.status(400).json({ error: 'الاسم قصير جداً' });
  }

  user.name = name;
  user.bio = bio;
  user.avatarUrl = avatarUrl;
  db.save();

  return res.json({ user: db.sanitizeUser(user, getOnlineUserIds()) });
});

// Search / list users
app.get('/api/users', authMiddleware, (req, res) => {
  const q = String(req.query.q || '').trim().toLowerCase();
  const onlineIds = getOnlineUserIds();

  const users = db.data.users
    .filter((u) => u.id !== req.userId)
    .filter((u) => {
      if (!q) return true;
      return (
        u.name.toLowerCase().includes(q) ||
        u.username.toLowerCase().includes(q) ||
        u.email.toLowerCase().includes(q)
      );
    })
    .map((u) => db.sanitizeUser(u, onlineIds))
    .sort((a, b) => Number(b.online) - Number(a.online) || a.name.localeCompare(b.name, 'ar'));

  return res.json({ users });
});

// List user conversations
app.get('/api/conversations', authMiddleware, (req, res) => {
  const onlineIds = getOnlineUserIds();
  const list = db.data.conversations
    .filter((c) => c.memberIds.includes(req.userId))
    .map((c) => db.formatConversation(c, req.userId, onlineIds))
    .sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));

  return res.json({ conversations: list });
});

// Get or create 1-to-1 conversation
app.post('/api/conversations/direct', authMiddleware, (req, res) => {
  const targetUserId = String(req.body.targetUserId || '').trim();
  if (!targetUserId || targetUserId === req.userId) {
    return res.status(400).json({ error: 'معرف المستخدم غير صالح' });
  }
  const target = db.findUserById(targetUserId);
  if (!target) {
    return res.status(404).json({ error: 'المستخدم غير موجود' });
  }

  let conv = db.findDirectConversation(req.userId, targetUserId);
  let created = false;
  if (!conv) {
    conv = {
      id: `c-${uuidv4().slice(0, 8)}`,
      isGroup: false,
      name: null,
      description: null,
      avatarColor: target.avatarColor || randomColor(),
      memberIds: [req.userId, targetUserId],
      adminIds: [req.userId, targetUserId],
      createdBy: req.userId,
      createdAt: Date.now(),
      updatedAt: Date.now(),
    };
    db.data.conversations.push(conv);
    db.save();
    created = true;
  }

  const onlineIds = getOnlineUserIds();
  const formatted = db.formatConversation(conv, req.userId, onlineIds);
  if (created) {
    notifyConversationMembers(io, conv, 'conversation:updated', (memberId, ids) =>
      db.formatConversation(conv, memberId, ids)
    );
  }
  return res.status(created ? 201 : 200).json({ conversation: formatted });
});

// Create group conversation
app.post('/api/conversations/group', authMiddleware, (req, res) => {
  const name = String(req.body.name || '').trim();
  const description = String(req.body.description || '').trim();
  const rawMembers = Array.isArray(req.body.memberIds) ? req.body.memberIds : [];

  if (!name || name.length < 2) {
    return res.status(400).json({ error: 'أدخل اسماً مناسباً للمجموعة' });
  }

  const validMemberSet = new Set([req.userId]);
  for (const id of rawMembers) {
    if (db.findUserById(id)) validMemberSet.add(id);
  }

  if (validMemberSet.size < 2) {
    return res.status(400).json({ error: 'اختر عضواً واحداً على الأقل لإضافة المجموعة' });
  }

  const conv = {
    id: `g-${uuidv4().slice(0, 8)}`,
    isGroup: true,
    name,
    description,
    avatarColor: randomColor(),
    memberIds: Array.from(validMemberSet),
    adminIds: [req.userId],
    createdBy: req.userId,
    createdAt: Date.now(),
    updatedAt: Date.now(),
  };

  db.data.conversations.push(conv);

  const systemMsg = {
    id: uuidv4(),
    conversationId: conv.id,
    senderId: req.userId,
    type: 'system',
    text: `تم إنشاء المجموعة "${name}"`,
    fileUrl: null,
    fileName: null,
    fileMime: null,
    fileSize: null,
    createdAt: Date.now(),
    deliveredTo: Array.from(validMemberSet),
    readBy: [req.userId],
  };
  db.data.messages.push(systemMsg);
  db.save();

  const onlineIds = getOnlineUserIds();
  notifyConversationMembers(io, conv, 'conversation:updated', (memberId, ids) =>
    db.formatConversation(conv, memberId, ids)
  );
  const formattedSysMsg = db.formatMessage(systemMsg, conv, onlineIds);
  notifyConversationMembers(io, conv, 'message:new', () => formattedSysMsg);

  return res.status(201).json({
    conversation: db.formatConversation(conv, req.userId, onlineIds),
  });
});

// Get messages for a conversation
app.get('/api/conversations/:id/messages', authMiddleware, (req, res) => {
  const conv = db.getConversationById(req.params.id);
  if (!conv || !conv.memberIds.includes(req.userId)) {
    return res.status(404).json({ error: 'المحادثة غير موجودة' });
  }

  const limit = Math.min(Number(req.query.limit) || 150, 500);
  const msgs = db.getMessagesForConversation(conv.id, limit);
  const onlineIds = getOnlineUserIds();

  // Mark delivered when fetched
  const deliveredIds = [];
  for (const m of msgs) {
    if (m.senderId !== req.userId) {
      if (!Array.isArray(m.deliveredTo)) m.deliveredTo = [];
      if (!m.deliveredTo.includes(req.userId)) {
        m.deliveredTo.push(req.userId);
        deliveredIds.push(m.id);
      }
    }
  }
  if (deliveredIds.length > 0) {
    db.save();
    notifyConversationMembers(io, conv, 'message:status', {
      conversationId: conv.id,
      messageIds: deliveredIds,
      status: 'delivered',
      userId: req.userId,
    });
  }

  return res.json({
    conversation: db.formatConversation(conv, req.userId, onlineIds),
    messages: msgs.map((m) => db.formatMessage(m, conv, onlineIds)),
  });
});

// File / Image upload
app.post('/api/upload', authMiddleware, upload.single('file'), (req, res) => {
  if (!req.file) {
    return res.status(400).json({ error: 'لم يتم إرفاق أي ملف' });
  }
  const originalName = Buffer.from(req.file.originalname || 'file', 'latin1').toString('utf8');
  const mimeType = req.file.mimetype || 'application/octet-stream';
  const isImage = isImageMime(mimeType, req.file.filename);
  const relativeUrl = `/uploads/${req.file.filename}`;

  return res.status(201).json({
    url: relativeUrl,
    filename: req.file.filename,
    originalName,
    mimeType,
    size: req.file.size,
    isImage,
  });
});

setupSocket(io);

function getLocalIps() {
  const ips = [];
  const nets = os.networkInterfaces();
  for (const name of Object.keys(nets)) {
    for (const net of nets[name] || []) {
      if (net.family === 'IPv4' && !net.internal) {
        ips.push(net.address);
      }
    }
  }
  return ips;
}

const PORT = Number(process.env.PORT) || 3000;
server.listen(PORT, '0.0.0.0', () => {
  console.log(`\n✅ Wesal Chat Server running on http://localhost:${PORT}`);
  console.log(`   Android Emulator URL : http://10.0.2.2:${PORT}`);
  const ips = getLocalIps();
  if (ips.length > 0) {
    console.log(`   LAN Device URLs      : ${ips.map((ip) => `http://${ip}:${PORT}`).join(', ')}`);
  }
  console.log(`   Demo accounts        : ahmed@wesal.app | sara@wesal.app | omar@wesal.app (pass: 123456)\n`);
});

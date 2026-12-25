const fs = require('fs');
const path = require('path');
const bcrypt = require('bcryptjs');
const { v4: uuidv4 } = require('uuid');

const DATA_DIR = path.join(__dirname, '..', 'data');
const DB_PATH = path.join(DATA_DIR, 'db.json');

const EMPTY_DB = {
  users: [],
  conversations: [],
  messages: [],
};

function ensureDataDir() {
  if (!fs.existsSync(DATA_DIR)) {
    fs.mkdirSync(DATA_DIR, { recursive: true });
  }
}

function seedInitialData(db) {
  if (db.users.length > 0) return false;

  const now = Date.now();
  const hash = bcrypt.hashSync('123456', 10);

  const ahmed = {
    id: 'u-ahmed',
    name: 'أحمد المنصور',
    username: 'ahmed',
    email: 'ahmed@wesal.app',
    passwordHash: hash,
    bio: 'مطور تطبيقات أندرويد • متاح للدردشة',
    avatarColor: '#0F766E',
    avatarUrl: null,
    lastSeen: now - 1000 * 60 * 5,
    createdAt: now - 1000 * 60 * 60 * 24 * 7,
  };

  const sara = {
    id: 'u-sara',
    name: 'سارة العلي',
    username: 'sara',
    email: 'sara@wesal.app',
    passwordHash: hash,
    bio: 'مصممة واجهات وتجربة مستخدم',
    avatarColor: '#7C3AED',
    avatarUrl: null,
    lastSeen: now - 1000 * 60 * 12,
    createdAt: now - 1000 * 60 * 60 * 24 * 6,
  };

  const omar = {
    id: 'u-omar',
    name: 'عمر خالد',
    username: 'omar',
    email: 'omar@wesal.app',
    passwordHash: hash,
    bio: 'مهندس برمجيات خلفية',
    avatarColor: '#D97706',
    avatarUrl: null,
    lastSeen: now - 1000 * 60 * 25,
    createdAt: now - 1000 * 60 * 60 * 24 * 5,
  };

  db.users.push(ahmed, sara, omar);

  const directConv = {
    id: 'c-ahmed-sara',
    isGroup: false,
    name: null,
    description: null,
    avatarColor: '#7C3AED',
    memberIds: [ahmed.id, sara.id],
    adminIds: [ahmed.id, sara.id],
    createdBy: ahmed.id,
    createdAt: now - 1000 * 60 * 60 * 3,
    updatedAt: now - 1000 * 60 * 15,
  };

  const groupConv = {
    id: 'c-welcome-group',
    isGroup: true,
    name: 'مجموعة الترحيب — وصال',
    description: 'مجموعة تجريبية لتجربة الدردشة الجماعية وإرسال الصور والملفات',
    avatarColor: '#0284C7',
    memberIds: [ahmed.id, sara.id, omar.id],
    adminIds: [ahmed.id],
    createdBy: ahmed.id,
    createdAt: now - 1000 * 60 * 60 * 5,
    updatedAt: now - 1000 * 60 * 8,
  };

  db.conversations.push(directConv, groupConv);

  db.messages.push(
    {
      id: uuidv4(),
      conversationId: directConv.id,
      senderId: sara.id,
      type: 'text',
      text: 'أهلاً أحمد! كيف حالك؟',
      fileUrl: null,
      fileName: null,
      fileMime: null,
      fileSize: null,
      createdAt: now - 1000 * 60 * 40,
      deliveredTo: [sara.id, ahmed.id],
      readBy: [sara.id, ahmed.id],
    },
    {
      id: uuidv4(),
      conversationId: directConv.id,
      senderId: ahmed.id,
      type: 'text',
      text: 'أهلاً سارة، بخير والحمد لله! الواجهة الجديدة لتطبيق وصال أصبحت جاهزة.',
      fileUrl: null,
      fileName: null,
      fileMime: null,
      fileSize: null,
      createdAt: now - 1000 * 60 * 32,
      deliveredTo: [ahmed.id, sara.id],
      readBy: [ahmed.id, sara.id],
    },
    {
      id: uuidv4(),
      conversationId: directConv.id,
      senderId: sara.id,
      type: 'text',
      text: 'رائع جداً! سأجرب إرسال الصور والملفات الآن.',
      fileUrl: null,
      fileName: null,
      fileMime: null,
      fileSize: null,
      createdAt: now - 1000 * 60 * 15,
      deliveredTo: [sara.id, ahmed.id],
      readBy: [sara.id],
    },
    {
      id: uuidv4(),
      conversationId: groupConv.id,
      senderId: ahmed.id,
      type: 'text',
      text: 'مرحباً بالجميع في تطبيق وصال للدردشة الفورية!',
      fileUrl: null,
      fileName: null,
      fileMime: null,
      fileSize: null,
      createdAt: now - 1000 * 60 * 60,
      deliveredTo: [ahmed.id, sara.id, omar.id],
      readBy: [ahmed.id, sara.id, omar.id],
    },
    {
      id: uuidv4(),
      conversationId: groupConv.id,
      senderId: omar.id,
      type: 'text',
      text: 'أهلاً شباب! الاتصال عبر Socket.io سريع جداً وممتاز.',
      fileUrl: null,
      fileName: null,
      fileMime: null,
      fileSize: null,
      createdAt: now - 1000 * 60 * 8,
      deliveredTo: [omar.id, ahmed.id, sara.id],
      readBy: [omar.id, sara.id],
    }
  );

  return true;
}

class JsonStore {
  constructor() {
    ensureDataDir();
    this.data = this.load();
    if (seedInitialData(this.data)) {
      this.save();
    }
  }

  load() {
    try {
      if (!fs.existsSync(DB_PATH)) {
        return structuredClone(EMPTY_DB);
      }
      const raw = fs.readFileSync(DB_PATH, 'utf8');
      const parsed = JSON.parse(raw);
      return {
        users: Array.isArray(parsed.users) ? parsed.users : [],
        conversations: Array.isArray(parsed.conversations) ? parsed.conversations : [],
        messages: Array.isArray(parsed.messages) ? parsed.messages : [],
      };
    } catch (err) {
      console.error('Failed to load db.json, resetting:', err.message);
      return structuredClone(EMPTY_DB);
    }
  }

  save() {
    ensureDataDir();
    const tmpPath = `${DB_PATH}.tmp`;
    fs.writeFileSync(tmpPath, JSON.stringify(this.data, null, 2), 'utf8');
    fs.renameSync(tmpPath, DB_PATH);
  }

  findUserById(id) {
    return this.data.users.find((u) => u.id === id) || null;
  }

  findUserByEmailOrUsername(identifier) {
    const normalized = String(identifier || '').trim().toLowerCase();
    return (
      this.data.users.find(
        (u) =>
          u.email.toLowerCase() === normalized ||
          u.username.toLowerCase() === normalized
      ) || null
    );
  }

  sanitizeUser(user, onlineUserIds = new Set()) {
    if (!user) return null;
    return {
      id: user.id,
      name: user.name,
      username: user.username,
      email: user.email,
      bio: user.bio || '',
      avatarColor: user.avatarColor || '#0F766E',
      avatarUrl: user.avatarUrl || null,
      online: onlineUserIds.has(user.id),
      lastSeen: user.lastSeen || Date.now(),
    };
  }

  getWelcomeGroup() {
    return this.data.conversations.find((c) => c.id === 'c-welcome-group') || null;
  }

  getConversationById(id) {
    return this.data.conversations.find((c) => c.id === id) || null;
  }

  findDirectConversation(userIdA, userIdB) {
    return (
      this.data.conversations.find(
        (c) =>
          !c.isGroup &&
          c.memberIds.length === 2 &&
          c.memberIds.includes(userIdA) &&
          c.memberIds.includes(userIdB)
      ) || null
    );
  }

  getMessagesForConversation(conversationId, limit = 150) {
    return this.data.messages
      .filter((m) => m.conversationId === conversationId)
      .sort((a, b) => a.createdAt - b.createdAt)
      .slice(-limit);
  }

  computeMessageStatus(message, conversation) {
    if (!message || !conversation) return 'sent';
    const others = conversation.memberIds.filter((id) => id !== message.senderId);
    if (others.length === 0) return 'read';
    const allRead = others.every((id) => (message.readBy || []).includes(id));
    if (allRead) return 'read';
    const anyRead = others.some((id) => (message.readBy || []).includes(id));
    if (anyRead && !conversation.isGroup) return 'read';
    const anyDelivered = others.some((id) => (message.deliveredTo || []).includes(id));
    if (anyDelivered) return 'delivered';
    return 'sent';
  }

  formatMessage(message, conversation, onlineUserIds = new Set()) {
    const sender = this.findUserById(message.senderId);
    return {
      id: message.id,
      conversationId: message.conversationId,
      senderId: message.senderId,
      senderName: sender ? sender.name : 'مستخدم',
      senderAvatarColor: sender ? sender.avatarColor : '#0F766E',
      senderAvatarUrl: sender ? sender.avatarUrl : null,
      type: message.type || 'text',
      text: message.text || '',
      fileUrl: message.fileUrl || null,
      fileName: message.fileName || null,
      fileMime: message.fileMime || null,
      fileSize: message.fileSize || null,
      createdAt: message.createdAt,
      status: this.computeMessageStatus(message, conversation),
      readBy: message.readBy || [],
      deliveredTo: message.deliveredTo || [],
      senderOnline: onlineUserIds.has(message.senderId),
    };
  }

  formatConversation(conversation, currentUserId, onlineUserIds = new Set()) {
    const members = conversation.memberIds
      .map((id) => this.findUserById(id))
      .filter(Boolean)
      .map((u) => this.sanitizeUser(u, onlineUserIds));

    const msgs = this.data.messages
      .filter((m) => m.conversationId === conversation.id)
      .sort((a, b) => a.createdAt - b.createdAt);

    const lastMsgRaw = msgs.length > 0 ? msgs[msgs.length - 1] : null;
    const lastMessage = lastMsgRaw
      ? this.formatMessage(lastMsgRaw, conversation, onlineUserIds)
      : null;

    const unreadCount = msgs.filter(
      (m) => m.senderId !== currentUserId && !(m.readBy || []).includes(currentUserId)
    ).length;

    const otherUser = !conversation.isGroup
      ? members.find((m) => m.id !== currentUserId) || members[0] || null
      : null;

    return {
      id: conversation.id,
      isGroup: Boolean(conversation.isGroup),
      title: conversation.isGroup
        ? conversation.name || 'مجموعة جديدة'
        : otherUser
        ? otherUser.name
        : 'محادثة',
      description: conversation.description || '',
      avatarColor: conversation.isGroup
        ? conversation.avatarColor || '#0284C7'
        : otherUser
        ? otherUser.avatarColor
        : '#0F766E',
      avatarUrl: otherUser ? otherUser.avatarUrl : null,
      online: conversation.isGroup ? false : Boolean(otherUser && otherUser.online),
      lastSeen: otherUser ? otherUser.lastSeen : null,
      otherUserId: otherUser ? otherUser.id : null,
      members,
      adminIds: conversation.adminIds || [],
      lastMessage,
      unreadCount,
      updatedAt: lastMessage ? lastMessage.createdAt : conversation.updatedAt || conversation.createdAt,
    };
  }
}

module.exports = new JsonStore();

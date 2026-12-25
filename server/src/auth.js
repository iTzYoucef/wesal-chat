const jwt = require('jsonwebtoken');

const JWT_SECRET = process.env.JWT_SECRET || 'wesal-chat-dev-secret-change-in-production';
const TOKEN_TTL = '30d';

function signToken(user) {
  return jwt.sign({ sub: user.id, username: user.username }, JWT_SECRET, {
    expiresIn: TOKEN_TTL,
  });
}

function verifyToken(token) {
  return jwt.verify(token, JWT_SECRET);
}

function authMiddleware(req, res, next) {
  const header = req.headers.authorization || '';
  const token = header.startsWith('Bearer ') ? header.slice(7).trim() : '';
  if (!token) {
    return res.status(401).json({ error: 'مطلوب تسجيل الدخول أولاً' });
  }
  try {
    const payload = verifyToken(token);
    req.userId = payload.sub;
    return next();
  } catch {
    return res.status(401).json({ error: 'انتهت صلاحية الجلسة، يرجى تسجيل الدخول مجدداً' });
  }
}

module.exports = {
  signToken,
  verifyToken,
  authMiddleware,
};

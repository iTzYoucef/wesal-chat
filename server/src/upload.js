const fs = require('fs');
const path = require('path');
const multer = require('multer');
const { v4: uuidv4 } = require('uuid');

const UPLOADS_DIR = path.join(__dirname, '..', 'uploads');
if (!fs.existsSync(UPLOADS_DIR)) {
  fs.mkdirSync(UPLOADS_DIR, { recursive: true });
}

const storage = multer.diskStorage({
  destination: (_req, _file, cb) => cb(null, UPLOADS_DIR),
  filename: (_req, file, cb) => {
    const ext = path.extname(file.originalname || '').slice(0, 12).toLowerCase();
    const safeExt = /^[a-z0-9.]+$/i.test(ext) ? ext : '';
    cb(null, `${Date.now()}-${uuidv4().slice(0, 8)}${safeExt}`);
  },
});

const upload = multer({
  storage,
  limits: {
    fileSize: 15 * 1024 * 1024, // 15 MB
  },
});

function isImageMime(mime = '', filename = '') {
  if (mime.startsWith('image/')) return true;
  return /\.(png|jpe?g|gif|webp|bmp)$/i.test(filename);
}

module.exports = {
  UPLOADS_DIR,
  upload,
  isImageMime,
};

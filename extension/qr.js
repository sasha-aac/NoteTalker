// Draws a QR code with the same rounded-dot style as the pastel-qr-generator project, using its
// vendored qrcode.js (loaded as a classic script, which defines the global `qrcode`).
// Dark dots on white are used instead of pastels so phone cameras scan it reliably.

export function drawQr(canvas, text, { size = 288, dot = '#2b2540', background = '#ffffff' } = {}) {
  const qr = globalThis.qrcode(0, 'M'); // type 0: smallest version that fits
  qr.addData(text, 'Byte');
  qr.make();

  const count = qr.getModuleCount();
  const margin = 2; // quiet zone, in modules
  const cell = size / (count + margin * 2);
  canvas.width = size;
  canvas.height = size;

  const ctx = canvas.getContext('2d');
  ctx.fillStyle = background;
  ctx.fillRect(0, 0, size, size);
  ctx.fillStyle = dot;
  const radius = cell * 0.28;
  for (let row = 0; row < count; row++) {
    for (let col = 0; col < count; col++) {
      if (qr.isDark(row, col)) roundedSquare(ctx, (col + margin) * cell, (row + margin) * cell, cell, radius);
    }
  }
}

export function clearQr(canvas) {
  canvas.getContext('2d').clearRect(0, 0, canvas.width, canvas.height);
}

function roundedSquare(ctx, x, y, size, radius) {
  const r = Math.min(radius, size / 2);
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.arcTo(x + size, y, x + size, y + size, r);
  ctx.arcTo(x + size, y + size, x, y + size, r);
  ctx.arcTo(x, y + size, x, y, r);
  ctx.arcTo(x, y, x + size, y, r);
  ctx.closePath();
  ctx.fill();
}

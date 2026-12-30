(() => {
  const snow = document.querySelector('.snow');
  const game = document.querySelector('#game');
  const enabled = matchMedia('(any-pointer: fine) and (prefers-reduced-motion: no-preference)');
  const canvas = document.createElement('canvas');
  const ctx = canvas.getContext('2d');
  if (!ctx) return;
  canvas.setAttribute('aria-hidden', 'true');
  canvas.style.cssText = 'position:fixed;inset:0;width:100%;height:100%;pointer-events:none;z-index:-1';
  const cursor = { x: 0, y: 0, time: 0, speed: 0, active: false };
  let width, height, flakes, last, frame;

  function resize() {
    width = innerWidth;
    height = innerHeight;
    const scale = Math.min(devicePixelRatio, 2);
    canvas.width = width * scale;
    canvas.height = height * scale;
    ctx.setTransform(scale, 0, 0, scale, 0, 0);
    flakes = Array.from({length: Math.min(320, Math.ceil(width * height / 8500))}, () => ({
      x: Math.random() * width, y: Math.random() * height,
      phase: Math.random() * 2 * Math.PI, size: 0.8 + Math.random() ** 2 * 1.8,
      color: Math.random() < 0.18 ? '#ffe9b6' : '#f3ffff',
      dx: 0, dy: 0, vx: 0, vy: 0
    }));
  }

  function move(e) {
    if (e.pointerType === 'touch') return;
    const dt = Math.max(4, e.timeStamp - cursor.time);
    const distance = Math.hypot(e.clientX - cursor.x, e.clientY - cursor.y);
    cursor.speed = cursor.active ? Math.min(1, distance / dt) : 0;
    cursor.x = e.clientX;
    cursor.y = e.clientY;
    cursor.time = e.timeStamp;
    cursor.active = true;
  }

  function leave() { cursor.active = false; }

  function draw(now) {
    const dt = Math.max(0, Math.min(0.04, (now - last) / 1000));
    last = now;
    cursor.speed *= Math.exp(-5 * dt);
    const radius = 145 + 60 * cursor.speed;
    ctx.clearRect(0, 0, width, height);
    for (const f of flakes) {
      f.y += dt * (7 + 7 * f.size);
      if (f.y > height + 85) f.y = -85;
      const x = f.x + 14 * Math.sin(now * 0.0007 + f.phase);
      const rx = x + f.dx - cursor.x, ry = f.y + f.dy - cursor.y;
      const distance = Math.hypot(rx, ry);
      // A soft push near the pointer, then a damped spring back to the falling path.
      const weight = cursor.active ? Math.max(0, 1 - distance / radius) ** 2 : 0;
      const force = weight * (3700 + 5200 * cursor.speed) / Math.max(1, distance);
      f.vx += (rx * force - 30 * f.dx - 8 * f.vx) * dt;
      f.vy += (ry * force - 30 * f.dy - 8 * f.vy) * dt;
      f.dx += f.vx * dt;
      f.dy += f.vy * dt;
      ctx.fillStyle = f.color;
      ctx.globalAlpha = 0.16 + f.size * 0.12 + weight * 0.35;
      ctx.beginPath();
      ctx.arc(x + f.dx, f.y + f.dy, f.size, 0, 2 * Math.PI);
      ctx.fill();
    }
    frame = requestAnimationFrame(draw);
  }

  function sync() {
    const run = enabled.matches && !game.open && !document.hidden;
    if (run === canvas.isConnected) return;
    if (run) {
      resize();
      snow.after(canvas);
      snow.hidden = true;
      window.addEventListener('resize', resize);
      window.addEventListener('pointermove', move);
      last = performance.now();
      frame = requestAnimationFrame(draw);
    } else {
      cancelAnimationFrame(frame);
      window.removeEventListener('resize', resize);
      window.removeEventListener('pointermove', move);
      leave();
      canvas.remove();
      snow.hidden = false;
    }
  }

  document.documentElement.addEventListener('pointerleave', leave);
  window.addEventListener('blur', leave);
  document.addEventListener('visibilitychange', sync);
  enabled.addEventListener('change', sync);
  new MutationObserver(sync).observe(game, {attributes: true, attributeFilter: ['open']});
  sync();
})();

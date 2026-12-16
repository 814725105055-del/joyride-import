const joy = document.querySelector('#joy');
const shadow = document.querySelector('#shadow');
const reduced = matchMedia('(prefers-reduced-motion: reduce)');
const clamp = (v, limit) => Math.max(-limit, Math.min(limit, v));
let x = 0, y = 0, vx = 0, vy = 0, tilt = 0, squash = 0;
let drag, frame, last = performance.now();

function wake() {
  if (!frame) frame = requestAnimationFrame(draw);
}

joy.onpointerdown = e => {
  if (drag || e.button !== 0) return;
  joy.setPointerCapture(e.pointerId);
  drag = { id: e.pointerId, x: e.clientX, y: e.clientY, time: e.timeStamp, distance: 0 };
  vx = vy = 0;
  wake();
};

joy.onpointermove = e => {
  if (drag?.id !== e.pointerId) return;
  const dx = e.clientX - drag.x, dy = e.clientY - drag.y;
  const dt = Math.max(0.008, (e.timeStamp - drag.time) / 1000);
  x += dx;
  y += dy;
  vx = .5 * vx + .5 * dx / dt;
  vy = .5 * vy + .5 * dy / dt;
  drag.distance += Math.hypot(dx, dy);
  Object.assign(drag, { x: e.clientX, y: e.clientY, time: e.timeStamp });
  wake();
};

function release(e) {
  if (drag?.id !== e.pointerId) return;
  const momentum = Math.exp(-(e.timeStamp - drag.time) / 55);
  vx = clamp(vx * momentum, 800);
  vy = clamp(vy * momentum, 800);
  if (drag.distance < 6 && e.type === 'pointerup') vy = -1200;
  drag = null;
  wake();
}
joy.onpointerup = joy.onpointercancel = joy.onlostpointercapture = release;
joy.onclick = e => {
  if (e.detail === 0 && !drag) { vy = -1200; wake(); }
};
reduced.onchange = wake;

function draw(now) {
  frame = 0;
  let dt = Math.min(.05, (now - last) / 1000);
  last = now;
  const bob = reduced.matches ? 0 : Math.sin(now * Math.PI / 4000);
  if (reduced.matches) {
    if (!drag) x = y = 0;
    tilt = squash = 0;
  } else {
    // Small steps keep the spring consistent on slower displays.
    while (dt > 0) {
      const h = Math.min(dt, 1 / 120);
      if (!drag) {
        vx -= (225 * x + 11 * vx) * h;
        vy -= (225 * (y + 10 * bob) + 11 * vy) * h;
        x += vx * h;
        y += vy * h;
      }
      // Lean behind the motion and stretch along the faster axis.
      const lean = clamp(x * .065 - vx * .009, 19);
      tilt += (lean + 3 * bob - tilt) * 12 * h;
      const stretch = clamp((Math.abs(vx) - Math.abs(vy)) / 13000, .13);
      squash += (stretch + (drag ? .055 : 0) - squash) * 19 * h;
      if (drag) {
        vx *= Math.exp(-12 * h);
        vy *= Math.exp(-12 * h);
      }
      dt -= h;
    }
  }
  joy.style.transform = `translate(${x}px,${y}px) rotate(${tilt}deg) scale(${1+squash},${1/(1+squash)})`;
  // Stop growing as Joy reaches the shadow, so it won't flare during a fast pull.
  const spread = 1 + clamp(Math.min(y, 20) / 160, .48);
  shadow.style.transform = `translateX(${x * .64}px) scale(${spread})`;
  // Center the fade on the shadow (32px gap plus half its 12px height).
  const fade = Math.max(0, Math.min(1, (y - 20) / 36));
  shadow.style.opacity = .26 * spread * (1 - fade * fade * (3 - 2 * fade));
  if (!reduced.matches) wake();
}
wake();

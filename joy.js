const joy = document.querySelector('#joy');
const shadow = document.querySelector('#shadow');
const reduced = matchMedia('(prefers-reduced-motion: reduce)');
const clamp = (v, limit) => Math.max(-limit, Math.min(limit, v));
let x = 0, y = 0, vx = 0, vy = 0, tilt = 0, squash = 0;
let drag, frame, last = performance.now();

// Keep layout coordinates separate from animated offsets so links stay clickable.
const page = document.querySelector('.page');
const items = [...document.querySelectorAll('nav a, footer div')].map(el =>
  ({ el, x: 0, y: 0, vx: 0, vy: 0 }));
let width, height, homeX, homeY, size, moving = false;
function measure() {
  width = page.clientWidth;
  height = page.clientHeight;
  size = joy.offsetWidth;
  homeX = joy.offsetLeft + size / 2;
  homeY = joy.offsetTop + size / 2;
  for (const b of items) {
    const box = b.el.getBoundingClientRect();
    b.w = box.width / 2;
    b.h = box.height / 2;
    b.cx = b.el.offsetLeft + b.w;
    b.cy = b.el.offsetTop + b.h;
  }
}
const layout = new ResizeObserver(measure);
for (const el of [page, joy, ...items.map(b => b.el)]) layout.observe(el);
measure();

// Rounded lobes follow the three corners and body of Joy's silhouette.
const shape = [[-.32,-.33,.13],[-.16,-.15,.24],[.09,-.15,.16],
  [.35,-.085,.11],[-.14,.08,.16],[-.14,.34,.13]];
function push(b, px, py, radius) {
  const dx = b.cx + b.x - px;
  const dy = b.cy + b.y - py;
  const edge = dx - clamp(dx, b.w - b.h);
  const distance = Math.hypot(edge, dy);
  const overlap = radius + b.h - distance;
  if (overlap <= 0) return;
  // A glancing hit slides the pill sideways. A centered hit pushes straight down.
  const nx = distance ? edge / distance : 0;
  const ny = distance ? dy / distance : 1;
  b.x += nx * overlap;
  b.y += ny * overlap;
  const inward = Math.min(0, b.vx * nx + b.vy * ny);
  b.vx -= inward * nx;
  b.vy -= inward * ny;
}

function constrain(b) {
  b.x = clamp(b.x, Math.max(0, width / 2 - b.w - 8));
  b.y = Math.max(8 + b.h - b.cy, Math.min(height - 8 - b.h - b.cy, b.y));
}

function moveItems(h, contact) {
  for (const b of items) {
    b.vx -= (195 * b.x + 17 * b.vx) * h;
    b.vy -= (195 * b.y + 17 * b.vy) * h;
    b.x += b.vx * h;
    b.y += b.vy * h;
  }
  const angle = tilt * Math.PI / 180;
  const c = Math.cos(angle), s = Math.sin(angle);
  if (contact) {
    for (const [u,v,r] of shape) {
      const dx = size * u * (1 + squash), dy = size * v / (1 + squash);
      for (const b of items) {
        push(b, homeX + x + c * dx - s * dy, homeY + y + s * dx + c * dy, size * r);
      }
    }
  }
  // Resolve only actual contacts. Multiple passes carry a push through the
  // stack and back from the screen edge without pulling distant items along.
  for (let pass = 0; pass < 32; pass++) {
    for (const b of items) constrain(b);
    let touched = false;
    for (let i = 1; i < items.length; i++) {
      const a = items[i-1], b = items[i];
      const gap = b.cy + b.y - a.cy - a.y;
      const overlap = a.h + b.h + .1 - gap;
      if (overlap <= .01 || Math.abs(a.cx + a.x - b.cx - b.x) >= a.w + b.w) continue;
      touched = true;
      a.y -= overlap / 2;
      b.y += overlap / 2;
      if (a.vy > b.vy) a.vy = b.vy = (a.vy + b.vy) / 2;
    }
    if (!touched) break;
  }
  for (const b of items) constrain(b);
}

function wake() {
  if (!frame) frame = requestAnimationFrame(draw);
}

joy.onpointerdown = e => {
  if (drag || e.button !== 0) return;
  joy.setPointerCapture(e.pointerId);
  moving = true;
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
      if (moving) moveItems(h, drag || Math.hypot(x, y) > 20);
      if (drag) {
        vx *= Math.exp(-12 * h);
        vy *= Math.exp(-12 * h);
      }
      dt -= h;
    }
  }
  if (moving) {
    moving = !reduced.matches && (!!drag || Math.hypot(x, y) > 20 ||
      items.some(b => Math.hypot(b.x, b.y, b.vx, b.vy) > .05));
    for (const b of items) {
      if (!moving) b.x = b.y = b.vx = b.vy = 0;
      b.el.style.translate = moving ? `${b.x}px ${b.y}px` : '';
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

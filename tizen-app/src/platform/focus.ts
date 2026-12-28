// Lightweight focus engine designed for 60fps D-pad responsiveness on Smart TVs.
// Avoids expensive per-keypress getComputedStyle() scans by relying strictly on
// data-focusable attributes and bounding-box geometry.

export type MoveDirection = 'up' | 'down' | 'left' | 'right';

export function getFocusableElements(root: ParentNode = document): HTMLElement[] {
  const nodes = root.querySelectorAll<HTMLElement>('[data-focusable="true"]');
  const out: HTMLElement[] = [];
  for (let i = 0; i < nodes.length; i += 1) {
    const el = nodes[i];
    if (el.offsetParent === null || el.hasAttribute('disabled')) continue;
    out.push(el);
  }
  return out;
}

export function clearFocusHighlight(): void {
  const stale = document.querySelectorAll<HTMLElement>('.tv-focused');
  for (let i = 0; i < stale.length; i += 1) {
    stale[i].classList.remove('tv-focused');
  }
}

export function focusElement(el: HTMLElement | null | undefined, scrollIntoView = true): void {
  if (!el) return;
  const prev = document.querySelectorAll<HTMLElement>('.tv-focused');
  for (let i = 0; i < prev.length; i += 1) {
    if (prev[i] !== el) prev[i].classList.remove('tv-focused');
  }
  el.classList.add('tv-focused');
  try {
    el.focus({ preventScroll: true });
  } catch {
    el.focus();
  }
  if (scrollIntoView) {
    el.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'auto' });
  }
}

export function getActiveFocusable(scope: ParentNode = document): HTMLElement | null {
  const active = document.activeElement as HTMLElement | null;
  if (active && active.dataset.focusable === 'true' && scope.contains(active)) {
    return active;
  }
  const marked = scope.querySelector<HTMLElement>('.tv-focused[data-focusable="true"]');
  if (marked && marked.offsetParent !== null) return marked;
  return null;
}

export function moveFocus(direction: MoveDirection, scope: ParentNode = document): HTMLElement | null {
  const all = getFocusableElements(scope);
  if (all.length === 0) return null;

  const current = getActiveFocusable(scope);
  if (!current) {
    focusElement(all[0]);
    return all[0];
  }

  // Optional explicit directional override for deterministic pane-to-pane jumps.
  const explicitKey =
    direction === 'left'
      ? 'focusLeft'
      : direction === 'right'
        ? 'focusRight'
        : direction === 'up'
          ? 'focusUp'
          : 'focusDown';
  const explicitTarget = current.dataset[explicitKey];
  if (explicitTarget) {
    const targetEl = scope.querySelector<HTMLElement>(explicitTarget);
    if (targetEl && targetEl.offsetParent !== null) {
      focusElement(targetEl);
      return targetEl;
    }
  }

  const cRect = current.getBoundingClientRect();
  const cx = cRect.left + cRect.width / 2;
  const cy = cRect.top + cRect.height / 2;
  const currentGroup = current.dataset.focusGroup || '';

  let best: HTMLElement | null = null;
  let bestScore = Infinity;

  for (let i = 0; i < all.length; i += 1) {
    const cand = all[i];
    if (cand === current) continue;

    const r = cand.getBoundingClientRect();
    const x = r.left + r.width / 2;
    const y = r.top + r.height / 2;
    const dx = x - cx;
    const dy = y - cy;

    let primary = 0;
    let cross = 0;
    let overlap = false;

    if (direction === 'right') {
      if (r.left < cRect.left + 4 && dx <= 6) continue;
      if (dx <= 2) continue;
      primary = Math.max(0, r.left - cRect.right);
      if (primary === 0) primary = dx;
      cross = Math.abs(dy);
      overlap = r.bottom > cRect.top + 4 && r.top < cRect.bottom - 4;
    } else if (direction === 'left') {
      if (r.right > cRect.right - 4 && dx >= -6) continue;
      if (dx >= -2) continue;
      primary = Math.max(0, cRect.left - r.right);
      if (primary === 0) primary = -dx;
      cross = Math.abs(dy);
      overlap = r.bottom > cRect.top + 4 && r.top < cRect.bottom - 4;
    } else if (direction === 'down') {
      if (r.top < cRect.top + 4 && dy <= 6) continue;
      if (dy <= 2) continue;
      primary = Math.max(0, r.top - cRect.bottom);
      if (primary === 0) primary = dy;
      cross = Math.abs(dx);
      overlap = r.right > cRect.left + 4 && r.left < cRect.right - 4;
    } else {
      if (r.bottom > cRect.bottom - 4 && dy >= -6) continue;
      if (dy >= -2) continue;
      primary = Math.max(0, cRect.top - r.bottom);
      if (primary === 0) primary = -dy;
      cross = Math.abs(dx);
      overlap = r.right > cRect.left + 4 && r.left < cRect.right - 4;
    }

    const sameGroup = currentGroup && cand.dataset.focusGroup === currentGroup;
    // Strongly prefer aligned items inside the same vertical/horizontal pane.
    const crossWeight = overlap ? 0.65 : 2.6;
    const groupBonus = sameGroup ? 0.85 : 1.15;
    const score = (primary + cross * crossWeight) * groupBonus;

    if (score < bestScore) {
      bestScore = score;
      best = cand;
    }
  }

  if (best) {
    focusElement(best);
  }
  return best;
}

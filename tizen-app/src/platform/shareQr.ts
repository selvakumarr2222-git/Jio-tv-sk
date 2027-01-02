import qrcode from 'qrcode-generator';
import { xhrRequest } from '../api/http';

const DPASTE_ENDPOINT = 'https://dpaste.com/api/v2/';

export function toRawTextUrl(pasteUrl: string): string {
  const clean = pasteUrl.trim().replace(/\/+$/, '');
  return clean.endsWith('.txt') ? clean : `${clean}.txt`;
}

/**
 * Generates a crisp high-contrast SVG QR code with a generous white quiet zone
 * so phone cameras scan reliably from a living-room couch.
 */
export function buildQrSvg(text: string): string {
  const qr = qrcode(0, 'M');
  qr.addData(text);
  qr.make();
  const count = qr.getModuleCount();
  const margin = 4;
  const size = count + margin * 2;
  let path = '';
  for (let r = 0; r < count; r += 1) {
    for (let c = 0; c < count; c += 1) {
      if (qr.isDark(r, c)) {
        path += `M${c + margin},${r + margin}h1v1h-1z`;
      }
    }
  }
  const safeLabel = text.replace(/["&<>]/g, '');
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${size} ${size}" shape-rendering="crispEdges" role="img" aria-label="QR code for ${safeLabel}">
    <rect width="${size}" height="${size}" fill="#ffffff"/>
    <path d="${path}" fill="#000000"/>
  </svg>`;
}

/**
 * Uploads an already-redacted diagnostic report to dpaste.com (24h auto-expiry, zero auth, CORS-enabled).
 * Called ONLY when the user explicitly clicks "Share QR".
 */
export async function uploadRedactedReport(
  reportText: string,
  title = 'JTV Live Diagnostic Log',
): Promise<string> {
  const trimmed = reportText.trim();
  if (!trimmed) {
    throw new Error('No diagnostic log content to share yet.');
  }
  const body =
    `content=${encodeURIComponent(trimmed.slice(0, 200_000))}` +
    `&title=${encodeURIComponent(title)}` +
    `&syntax=text` +
    `&expiry_days=1`;

  const res = await xhrRequest({
    method: 'POST',
    url: DPASTE_ENDPOINT,
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body,
    timeoutMs: 15000,
  });

  if (res.status < 200 || res.status >= 300) {
    throw new Error(`Upload failed (HTTP ${res.status}). Check TV internet or use Full-Screen View.`);
  }

  const url = res.responseText.trim().split(/\s+/)[0] || '';
  if (!/^https:\/\/dpaste\.com\/[A-Za-z0-9]+/i.test(url)) {
    throw new Error('Unexpected response from paste service. Try Full-Screen View.');
  }
  return url;
}

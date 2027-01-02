import { logDiag } from '../platform/storage';

export interface XhrRequestOptions {
  method?: 'GET' | 'POST';
  url: string;
  headers?: Record<string, string>;
  body?: string;
  timeoutMs?: number;
  withCredentials?: boolean;
}

export interface XhrResponse {
  status: number;
  statusText: string;
  responseText: string;
  headers: string;
}

// Headers browsers strictly forbid setting from JS; we skip them cleanly rather than warning.
const FORBIDDEN_HEADERS = new Set([
  'user-agent',
  'origin',
  'referer',
  'cookie',
  'host',
  'content-length',
  'accept-encoding',
  'connection',
]);

function safeLogUrl(raw: string): string {
  try {
    const u = new URL(raw);
    const p = u.pathname.length > 120 ? `${u.pathname.slice(0, 96)}…(${u.pathname.length}c)` : u.pathname;
    return `${u.protocol}//${u.host}${p}`;
  } catch {
    return raw.split('?')[0].slice(0, 140);
  }
}

export function xhrRequest(opts: XhrRequestOptions): Promise<XhrResponse> {
  return new Promise((resolve, reject) => {
    const started = Date.now();
    const method = opts.method || 'GET';
    const xhr = new XMLHttpRequest();
    xhr.open(method, opts.url, true);
    xhr.timeout = opts.timeoutMs ?? 12000;
    xhr.withCredentials = Boolean(opts.withCredentials);

    if (opts.headers) {
      for (const [k, v] of Object.entries(opts.headers)) {
        if (!v) continue;
        if (FORBIDDEN_HEADERS.has(k.toLowerCase())) continue;
        try {
          xhr.setRequestHeader(k, v);
        } catch {
          // Ignore any header restricted by the current WebView build.
        }
      }
    }

    xhr.onload = () => {
      const elapsed = Date.now() - started;
      if (xhr.status >= 400) {
        logDiag('warn', 'XHR', `${method} ${safeLogUrl(opts.url)} -> HTTP ${xhr.status} (${elapsed}ms)`);
      } else if (elapsed > 5000) {
        logDiag('warn', 'XHR', `Slow ${method} ${safeLogUrl(opts.url)} -> HTTP ${xhr.status} (${elapsed}ms)`);
      }
      resolve({
        status: xhr.status,
        statusText: xhr.statusText,
        responseText: xhr.responseText || '',
        headers: xhr.getAllResponseHeaders() || '',
      });
    };

    xhr.onerror = () => {
      const elapsed = Date.now() - started;
      logDiag('error', 'XHR', `Network/CORS failure: ${method} ${safeLogUrl(opts.url)} (${elapsed}ms)`);
      let host = opts.url;
      try {
        host = new URL(opts.url).hostname;
      } catch {
        // Keep raw URL string when invalid.
      }
      reject(new Error(`Network or CORS error calling ${host}`));
    };

    xhr.ontimeout = () => {
      logDiag('warn', 'XHR', `Timeout (${xhr.timeout}ms): ${method} ${safeLogUrl(opts.url)}`);
      reject(new Error(`Request timed out (${xhr.timeout}ms)`));
    };

    xhr.send(opts.body ?? null);
  });
}

export function xhrBinary(
  url: string,
  headers?: Record<string, string>,
  timeoutMs = 12000,
): Promise<{ status: number; data: ArrayBuffer }> {
  return new Promise((resolve, reject) => {
    const started = Date.now();
    const xhr = new XMLHttpRequest();
    xhr.open('GET', url, true);
    xhr.responseType = 'arraybuffer';
    xhr.timeout = timeoutMs;

    if (headers) {
      for (const [k, v] of Object.entries(headers)) {
        if (!v || FORBIDDEN_HEADERS.has(k.toLowerCase())) continue;
        try {
          xhr.setRequestHeader(k, v);
        } catch {
          // Ignore restricted headers.
        }
      }
    }

    xhr.onload = () => {
      if (xhr.status >= 400) {
        logDiag('warn', 'XHR_BIN', `GET ${safeLogUrl(url)} -> HTTP ${xhr.status} (${Date.now() - started}ms)`);
      }
      resolve({ status: xhr.status, data: xhr.response as ArrayBuffer });
    };
    xhr.onerror = () => {
      logDiag('error', 'XHR_BIN', `Network/CORS failure: GET ${safeLogUrl(url)}`);
      reject(new Error(`Key/binary XHR failed: ${safeLogUrl(url)}`));
    };
    xhr.ontimeout = () => {
      logDiag('warn', 'XHR_BIN', `Timeout (${xhr.timeout}ms): GET ${safeLogUrl(url)}`);
      reject(new Error(`Key/binary XHR timeout: ${safeLogUrl(url)}`));
    };
    xhr.send();
  });
}

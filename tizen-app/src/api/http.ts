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

export function xhrRequest(opts: XhrRequestOptions): Promise<XhrResponse> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open(opts.method || 'GET', opts.url, true);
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
      resolve({
        status: xhr.status,
        statusText: xhr.statusText,
        responseText: xhr.responseText || '',
        headers: xhr.getAllResponseHeaders() || '',
      });
    };

    xhr.onerror = () => {
      logDiag('error', 'XHR', `Network/CORS failure: ${opts.method || 'GET'} ${opts.url}`);
      let host = opts.url;
      try {
        host = new URL(opts.url).hostname;
      } catch {
        // Keep raw URL string when invalid.
      }
      reject(new Error(`Network or CORS error calling ${host}`));
    };

    xhr.ontimeout = () => {
      logDiag('warn', 'XHR', `Timeout (${xhr.timeout}ms): ${opts.url}`);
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
      resolve({ status: xhr.status, data: xhr.response as ArrayBuffer });
    };
    xhr.onerror = () => reject(new Error(`Key/binary XHR failed: ${url}`));
    xhr.ontimeout = () => reject(new Error(`Key/binary XHR timeout: ${url}`));
    xhr.send();
  });
}

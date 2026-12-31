export class ApiError extends Error {
  status: number;
  code: number;

  constructor(message: string, status: number, code = -1) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
  }
}

/** 后端统一响应体：{code, msg, data}，code === 0 表示成功。 */
interface Envelope<T> {
  code: number;
  msg: string;
  data: T;
}

function isEnvelope(value: unknown): value is Envelope<unknown> {
  return (
    !!value &&
    typeof value === 'object' &&
    'code' in value &&
    'msg' in value &&
    'data' in value
  );
}

/** 成功的响应解包 data；非 0 业务码按错误处理，保留 HTTP 状态码与业务码。 */
function unwrapEnvelope<T>(raw: unknown, status: number): T {
  if (!isEnvelope(raw)) {
    return raw as T;
  }
  if (raw.code !== 0) {
    throw new ApiError(raw.msg || '业务处理失败（code=' + raw.code + '）', status, raw.code);
  }
  return raw.data as T;
}

async function request<T>(method: string, url: string, body?: unknown, signal?: AbortSignal): Promise<T> {
  let res: Response;
  try {
    res = await fetch(url, {
      method,
      headers: body !== undefined ? { 'Content-Type': 'application/json' } : undefined,
      body: body !== undefined ? JSON.stringify(body) : undefined,
      cache: 'no-store',
      signal,
    });
  } catch (e) {
    throw new ApiError('无法连接后端（确认 docker compose 与后端脚本已启动）: ' + (e as Error).message, 0);
  }
  const text = await res.text();
  let data: unknown = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = text;
    }
  }
  if (!res.ok) {
    let message = res.statusText;
    let code = -1;
    if (isEnvelope(data)) {
      message = data.msg;
      code = data.code;
    } else if (data && typeof data === 'object' && 'message' in data) {
      message = String((data as { message: unknown }).message);
    } else if (typeof data === 'string' && data) {
      message = data;
    }
    throw new ApiError(message || '请求失败 ' + res.status, res.status, code);
  }
  return unwrapEnvelope<T>(data, res.status);
}

export const api = {
  get<T>(url: string, signal?: AbortSignal): Promise<T> {
    return request<T>('GET', url, undefined, signal);
  },
  post<T>(url: string, body: unknown = {}): Promise<T> {
    return request<T>('POST', url, body);
  },
  put<T>(url: string, body: unknown = {}): Promise<T> {
    return request<T>('PUT', url, body);
  },
  del<T>(url: string): Promise<T> {
    return request<T>('DELETE', url);
  },
};

export interface RawResult {
  status: number;
  ok: boolean;
  data: unknown;
  elapsedMs: number;
}

let rawSeq = 0;

/**
 * 不走异常分支的原始请求，用于并发轰炸观察 200 / 429 等状态码。
 * 同一个 URL 并发 fetch 时，浏览器的 HTTP 缓存锁会把它们排队串行（实测 8 个请求变成 8×300ms 顺序执行），
 * 所以这里每个请求追加唯一查询参数并禁用缓存，保证真正并发。
 * 返回的 data 已从统一响应体 {code,msg,data} 中解包，保留 HTTP status 供调用方判断 200/429。
 */
export async function rawGet(url: string): Promise<RawResult> {
  const start = performance.now();
  rawSeq += 1;
  const sep = url.includes('?') ? '&' : '?';
  const uniqueUrl = url + sep + '_ts=' + Date.now() + '_' + rawSeq;
  try {
    const res = await fetch(uniqueUrl, { cache: 'no-store' });
    const text = await res.text();
    let data: unknown = text;
    try {
      data = JSON.parse(text);
      if (isEnvelope(data)) {
        data = data.data;
      }
    } catch {
      // keep text
    }
    return { status: res.status, ok: res.ok, data, elapsedMs: performance.now() - start };
  } catch (e) {
    return {
      status: 0,
      ok: false,
      data: { error: (e as Error).message },
      elapsedMs: performance.now() - start,
    };
  }
}

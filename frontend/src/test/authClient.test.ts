import { beforeEach, afterEach, describe, expect, it, vi } from "vitest";
import {
  AxiosError,
  type AxiosResponse,
  type AxiosAdapter,
  type InternalAxiosRequestConfig,
} from "axios";
import {
  apiClient,
  authTransport,
  refreshSession,
  registerAuthBridge,
} from "../api/client";
import type { AuthSession } from "../types/auth";
const initial: AuthSession = {
  user: {
    id: "customer-a",
    email: "a@uit.edu.vn",
    fullName: "A",
    role: "CUSTOMER",
    isVerified: true,
  },
  accessToken: "old-access",
  tokenType: "Bearer",
};
const reply = (
  config: InternalAxiosRequestConfig,
  data: unknown,
  status = 200,
): AxiosResponse => ({
  config,
  data,
  status,
  statusText: String(status),
  headers: {},
});
function reject(config: InternalAxiosRequestConfig, status: number): never {
  throw new AxiosError(
    "Rejected",
    "ERR_BAD_RESPONSE",
    config,
    undefined,
    reply(config, { message: "Rejected" }, status),
  );
}
let session: AuthSession | null;
let refreshAdapter: AxiosAdapter;
let sync: ReturnType<typeof vi.fn<() => Promise<void>>>;
let write: ReturnType<typeof vi.fn<(s: AuthSession) => void>>;
let clear: ReturnType<typeof vi.fn<() => void>>;
const rotate = (config: InternalAxiosRequestConfig) =>
  reply(config, {
    data: {
      token: "new-access",
      userId: "customer-a",
      email: initial.user.email,
      fullName: "A",
      role: "CUSTOMER",
      isVerified: true,
      tokenType: "Bearer",
    },
  });
beforeEach(() => {
  session = structuredClone(initial);
  authTransport.defaults.adapter = config => config.method === "get"
    ? Promise.resolve(reply(config, { data: { csrfToken: "test-csrf" } })) : refreshAdapter(config);
  sync = vi.fn(async () => {});
  write = vi.fn((s) => {
    session = s;
  });
  clear = vi.fn(() => {
    session = null;
  });
  registerAuthBridge({ read: () => session, write, clear, sync });
  Object.defineProperty(navigator, "locks", {
    configurable: true,
    value: {
      request: async (_: string, work: () => Promise<unknown>) => work(),
    },
  });
});
afterEach(() => {
  delete apiClient.defaults.adapter;
  delete authTransport.defaults.adapter;
});
describe("session refresh", () => {
  it("coalesces concurrent 401s into one rotating refresh and retries each request", async () => {
    const refresh = vi.fn(async (c: InternalAxiosRequestConfig) => {
      await new Promise((r) => setTimeout(r, 10));
      return rotate(c);
    });
    refreshAdapter = refresh;
    apiClient.defaults.adapter = async (c) => {
      if (c.headers.get("Authorization") === "Bearer old-access")
        return reject(c, 401);
      return reply(c, { ok: true });
    };
    const result = await Promise.all([
      apiClient.get("/private/a"),
      apiClient.get("/private/b"),
      apiClient.get("/private/c"),
    ]);
    expect(refresh).toHaveBeenCalledTimes(1);
    expect(result.every((r) => r.data.ok)).toBe(true);
    expect(session?.accessToken).toBe("new-access");
  });
  it("reuses a token already rotated in this tab", async () => {
    sync.mockImplementation(async () => {
      session = {
        ...initial,
        accessToken: "tab-access",
      };
    });
    const refresh = vi.fn();
    refreshAdapter = refresh;
    expect((await refreshSession()).accessToken).toBe("tab-access");
    expect(refresh).not.toHaveBeenCalled();
  });
  it("never resurrects a session if logout occurs during refresh", async () => {
    let release: () => void = () => {};
    const wait = new Promise<void>((r) => {
      release = r;
    });
    refreshAdapter = async (c) => {
      await wait;
      return rotate(c);
    };
    const pending = refreshSession();
    await vi.waitFor(() => expect(sync).toHaveBeenCalled());
    session = null;
    release();
    await expect(pending).rejects.toThrow("Phiên đăng nhập đã thay đổi");
    expect(write).not.toHaveBeenCalled();
  });
  it("clears a definitively revoked refresh token", async () => {
    refreshAdapter = async (c) => reject(c, 401);
    await expect(refreshSession()).rejects.toBeInstanceOf(AxiosError);
    expect(clear).toHaveBeenCalledOnce();
    expect(session).toBeNull();
  });
  it("keeps the session after a transient refresh network failure", async () => {
    refreshAdapter = async (c) => {
      throw new AxiosError("Network", "ERR_NETWORK", c);
    };
    await expect(refreshSession()).rejects.toBeInstanceOf(AxiosError);
    expect(clear).not.toHaveBeenCalled();
    expect(session?.accessToken).toBe("old-access");
  });
  it("does not rotate on forbidden responses or auth failures", async () => {
    const refresh = vi.fn();
    refreshAdapter = refresh;
    apiClient.defaults.adapter = async (c) =>
      reject(c, c.url?.startsWith("/api/v1/auth/") ? 401 : 403);
    await expect(apiClient.get("/private")).rejects.toBeInstanceOf(AxiosError);
    await expect(apiClient.post("/api/v1/auth/login")).rejects.toBeInstanceOf(
      AxiosError,
    );
    expect(refresh).not.toHaveBeenCalled();
  });
  it("retries a protected request at most once", async () => {
    const refresh = vi.fn(async (c) => rotate(c));
    refreshAdapter = refresh;
    const protectedCall = vi.fn(async (c) => reject(c, 401));
    apiClient.defaults.adapter = protectedCall;
    await expect(apiClient.get("/private")).rejects.toBeInstanceOf(AxiosError);
    expect(refresh).toHaveBeenCalledOnce();
    expect(protectedCall).toHaveBeenCalledTimes(2);
  });
  it("signs out and stops when the retry with the fresh token is refused as well", async () => {
    const refresh = vi.fn(async (c: InternalAxiosRequestConfig) => rotate(c));
    refreshAdapter = refresh;
    const protectedCall = vi.fn(async (c: InternalAxiosRequestConfig) => reject(c, 401));
    apiClient.defaults.adapter = protectedCall;

    await expect(apiClient.get("/private")).rejects.toBeInstanceOf(AxiosError);
    expect(refresh).toHaveBeenCalledOnce();
    expect(protectedCall).toHaveBeenCalledTimes(2);
    expect(clear).toHaveBeenCalledOnce();
    expect(session).toBeNull();

    // Every later request goes out unauthenticated and nothing refreshes again: the loop is closed.
    await expect(apiClient.get("/private/other")).rejects.toBeInstanceOf(AxiosError);
    await expect(apiClient.get("/private/another")).rejects.toBeInstanceOf(AxiosError);
    expect(refresh).toHaveBeenCalledOnce();
  });
  it("never starts a refresh for a 503 or any other server fault", async () => {
    const refresh = vi.fn();
    refreshAdapter = refresh;
    for (const status of [500, 502, 503, 504]) {
      apiClient.defaults.adapter = async (c) => reject(c, status);
      await expect(apiClient.get("/private")).rejects.toBeInstanceOf(AxiosError);
    }
    expect(refresh).not.toHaveBeenCalled();
    expect(clear).not.toHaveBeenCalled();
    expect(session?.accessToken).toBe("old-access");
  });
  it("keeps the session when the refresh endpoint itself answers 503", async () => {
    refreshAdapter = async (c) => reject(c, 503);
    apiClient.defaults.adapter = async (c) => reject(c, 401);
    await expect(apiClient.get("/private")).rejects.toBeInstanceOf(AxiosError);
    expect(clear).not.toHaveBeenCalled();
    expect(session?.accessToken).toBe("old-access");
  });
  it("shares one refresh between many requests and still retries each at most once", async () => {
    const refresh = vi.fn(async (c: InternalAxiosRequestConfig) => { await new Promise((r) => setTimeout(r, 5)); return rotate(c); });
    refreshAdapter = refresh;
    const calls = vi.fn(async (c: InternalAxiosRequestConfig) => reject(c, 401));
    apiClient.defaults.adapter = calls;
    const results = await Promise.allSettled([apiClient.get("/a"), apiClient.get("/b"), apiClient.get("/c")]);
    expect(results.every((r) => r.status === "rejected")).toBe(true);
    expect(refresh).toHaveBeenCalledOnce();
    expect(calls).toHaveBeenCalledTimes(6);   // 3 originals + 3 single retries, never more
  });
  it("does not overwrite a different account that signs in while refresh is pending", async () => {
    let release: () => void = () => {};
    const wait = new Promise<void>((r) => {
      release = r;
    });
    refreshAdapter = async (c) => {
      await wait;
      return rotate(c);
    };
    const pending = refreshSession();
    await vi.waitFor(() => expect(sync).toHaveBeenCalled());
    session = {
      ...initial,
      user: { ...initial.user, id: "other-user" },
    };
    release();
    await expect(pending).rejects.toThrow();
    expect(session?.user.id).toBe("other-user");
    expect(write).not.toHaveBeenCalled();
  });
});

it("never retries a request from the previous account with a new account token", async () => {
  let release: () => void = () => {};
  const wait = new Promise<void>((r) => {
    release = r;
  });
  const refresh = vi.fn();
  refreshAdapter = refresh;
  const calls = vi.fn(async (config: InternalAxiosRequestConfig) => {
    await wait;
    return reject(config, 401);
  });
  apiClient.defaults.adapter = calls;
  const pending = apiClient.post("/private/order", { quantity: 1 });
  await vi.waitFor(() => expect(calls).toHaveBeenCalledOnce());
  session = {
    ...initial,
    user: { ...initial.user, id: "other" },
    accessToken: "other-access",
  };
  release();
  await expect(pending).rejects.toBeInstanceOf(AxiosError);
  expect(calls).toHaveBeenCalledOnce();
  expect(refresh).not.toHaveBeenCalled();
});

it("does not send a stale default Authorization header after logout", async () => {
  session = null;
  apiClient.defaults.headers.common.Authorization = "Bearer old-access";
  apiClient.defaults.adapter = async (config) =>
    reply(config, { authorization: config.headers.get("Authorization") });
  expect(
    (await apiClient.get("/api/v1/public/orders")).data.authorization,
  ).toBeUndefined();
  delete apiClient.defaults.headers.common.Authorization;
});

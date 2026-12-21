import type { AIRequest, AIResult, TrustedAITransport } from "./ai-client";

/**
 * Transport adapter for an AppMechanic-owned Python subprocess.
 * The caller supplies a private JSON-lines exchange function, which must serialize
 * requests and responses on one process and must not log source or provider output.
 */
export type JsonLineExchange = (line: string) => Promise<string>;

export class WindowsAIHost implements TrustedAITransport {
  constructor(private readonly exchange: JsonLineExchange) {}

  async dispatch(request: AIRequest): Promise<AIResult> {
    const line = JSON.stringify(request);
    if (new TextEncoder().encode(line + "\n").length > 256 * 1024)
      return { ok: false, error: { code: "request_too_large", message: "Request too large", retryable: false } };
    try {
      const raw = await this.exchange(line + "\n");
      const result: unknown = JSON.parse(raw);
      if (!result || typeof result !== "object" || !("ok" in result) ||
          typeof (result as {ok: unknown}).ok !== "boolean")
        throw new Error("Invalid response envelope");
      return result as AIResult;
    } catch {
      return { ok: false, error: { code: "host_transport_error", message: "AI host unavailable", retryable: true } };
    }
  }
}

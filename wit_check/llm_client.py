"""Zero-dependency LLM client (OpenAI, Anthropic, Gemini, and dry-run mode)."""

from __future__ import annotations

import json
import os
import urllib.error
import urllib.request

from wit_check.models import WITContext

DEFAULT_MODELS = {
    "openai": "gpt-4o-mini",
    "anthropic": "claude-3-5-haiku-latest",
    "gemini": "gemini-2.5-flash",
    "dry-run": "deterministic-dry-run",
}


def generate_test_response(
    prompt: str,
    ctx: WITContext,
    provider: str = "dry-run",
    model: str | None = None,
    api_key: str | None = None,
    timeout_s: int = 60,
) -> tuple[str, str]:
    """Return (raw_response_text, resolved_model_name)."""
    resolved_model = model or DEFAULT_MODELS.get(provider, "unknown")
    if provider == "dry-run":
        return _dry_run_stub(ctx), resolved_model

    if provider == "openai":
        key = api_key or os.environ.get("OPENAI_API_KEY") or os.environ.get("LLM_API_KEY")
        if not key:
            raise RuntimeError("Missing API key for OpenAI (set OPENAI_API_KEY or LLM_API_KEY).")
        base_url = os.environ.get("OPENAI_BASE_URL", "https://api.openai.com/v1").rstrip("/")
        payload = {
            "model": resolved_model,
            "temperature": 0.0,
            "messages": [
                {"role": "system", "content": "You write clean, compilable Java regression tests."},
                {"role": "user", "content": prompt},
            ],
        }
        data = _post_json(
            f"{base_url}/chat/completions",
            payload,
            {"Authorization": f"Bearer {key}", "Content-Type": "application/json"},
            timeout_s,
        )
        return data["choices"][0]["message"]["content"], resolved_model

    if provider == "anthropic":
        key = api_key or os.environ.get("ANTHROPIC_API_KEY") or os.environ.get("LLM_API_KEY")
        if not key:
            raise RuntimeError(
                "Missing API key for Anthropic (set ANTHROPIC_API_KEY or LLM_API_KEY)."
            )
        payload = {
            "model": resolved_model,
            "max_tokens": 2048,
            "temperature": 0.0,
            "messages": [{"role": "user", "content": prompt}],
        }
        data = _post_json(
            "https://api.anthropic.com/v1/messages",
            payload,
            {
                "x-api-key": key,
                "anthropic-version": "2023-06-01",
                "Content-Type": "application/json",
            },
            timeout_s,
        )
        blocks = [b["text"] for b in data.get("content", []) if b.get("type") == "text"]
        return "\n".join(blocks), resolved_model

    if provider == "gemini":
        key = api_key or os.environ.get("GEMINI_API_KEY") or os.environ.get("LLM_API_KEY")
        if not key:
            raise RuntimeError("Missing API key for Gemini (set GEMINI_API_KEY or LLM_API_KEY).")
        url = (
            f"https://generativelanguage.googleapis.com/v1beta/models/"
            f"{resolved_model}:generateContent?key={key}"
        )
        payload = {
            "contents": [{"parts": [{"text": prompt}]}],
            "generationConfig": {"temperature": 0.0},
        }
        data = _post_json(url, payload, {"Content-Type": "application/json"}, timeout_s)
        parts = data["candidates"][0]["content"]["parts"]
        return "\n".join(p.get("text", "") for p in parts), resolved_model

    raise ValueError(f"Unsupported provider '{provider}'. Use: openai, anthropic, gemini, dry-run.")


def _post_json(url: str, payload: dict, headers: dict[str, str], timeout_s: int) -> dict:
    req = urllib.request.Request(
        url, data=json.dumps(payload).encode("utf-8"), headers=headers, method="POST"
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout_s) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        body = exc.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"LLM API HTTP {exc.code}: {body[:400]}") from exc


def _dry_run_stub(ctx: WITContext) -> str:
    """Deterministic runnable Java stub for CI self-tests and offline demos."""
    m = ctx.method
    test_name = f"{m.class_name}_{m.method_name.replace('<', '').replace('>', '')}WITTest"
    pkg = f"package {m.package_name};\n\n" if m.package_name else ""
    guard_comments = "\n".join(f"        // WIT guard: {p}" for p in ctx.wit_preconditions) or (
        "        // No explicit exception preconditions detected."
    )
    code = (
        f"{pkg}public class {test_name} {{\n"
        "    public static void main(String[] args) {\n"
        f"{guard_comments}\n"
        f'        System.out.println("WITCheck dry-run scaffold ready for {m.qualified_name}");\n'
        "    }\n"
        "}\n"
    )
    return f"```java\n{code}```\n"

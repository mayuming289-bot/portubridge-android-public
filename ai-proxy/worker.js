export default {
  async fetch(request, env) {
    const cors = {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "POST, OPTIONS",
      "Access-Control-Allow-Headers": "Content-Type",
      "Content-Type": "application/json; charset=utf-8"
    };
    if (request.method === "OPTIONS") return new Response(null, { headers: cors });
    const url = new URL(request.url);
    if (url.pathname !== "/translate" || request.method !== "POST")
      return new Response(JSON.stringify({ error: "Not found" }), { status: 404, headers: cors });
    if (!env.AI_API_KEY || !env.AI_BASE_URL || !env.AI_MODEL)
      return new Response(JSON.stringify({ error: "AI proxy is not configured" }), { status: 503, headers: cors });
    try {
      const body = await request.json();
      const { text, source, target, mode } = body || {};
      if (typeof text !== "string" || !text.trim() || text.length > 5000 ||
          typeof source !== "string" || typeof target !== "string")
        return new Response(JSON.stringify({ error: "Invalid request" }), { status: 400, headers: cors });
      const prompt = [
        "You are a professional multilingual translator.",
        "Translate the user's text faithfully from the source language to the target language.",
        "Preserve meaning, names, numbers, formatting and tone. For Portuguese, distinguish Brazilian pt-BR and European pt-PT.",
        "For conversation mode, use natural spoken language. For photo/OCR text, preserve line breaks where useful.",
        "Return only the translated text, without explanations or quotation marks."
      ].join(" ");
      const upstream = await fetch(env.AI_BASE_URL.replace(/\\/$/, "") + "/v1/chat/completions", {
        method: "POST",
        headers: { "Authorization": "Bearer " + env.AI_API_KEY, "Content-Type": "application/json" },
        body: JSON.stringify({
          model: env.AI_MODEL,
          temperature: 0.2,
          messages: [
            { role: "system", content: prompt + " Source: " + source + ". Target: " + target + ". Mode: " + (mode || "text") + "." },
            { role: "user", content: text }
          ]
        })
      });
      const data = await upstream.json();
      if (!upstream.ok) return new Response(JSON.stringify({ error: "AI provider error", detail: data.error?.message || upstream.statusText }), { status: 502, headers: cors });
      const translation = data.choices?.[0]?.message?.content?.trim();
      if (!translation) return new Response(JSON.stringify({ error: "Empty AI response" }), { status: 502, headers: cors });
      return new Response(JSON.stringify({ translation }), { headers: cors });
    } catch (error) {
      return new Response(JSON.stringify({ error: "Request failed", detail: String(error) }), { status: 500, headers: cors });
    }
  }
};

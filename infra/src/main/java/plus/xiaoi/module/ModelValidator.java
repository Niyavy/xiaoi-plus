package plus.xiaoi.module;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

/**
 * 模型连通性校验（纯 JVM，无 android 依赖，可桌面单测）。
 *
 * 用真实探针代替"字段填没填"的伪校验：向 baseUrl 发一个 max_tokens=1 的
 * 最小 chat/completions 请求，按响应区分：
 *   ok      200 且返回了 choices
 *   auth    401/403：密钥无效或被拒
 *   model   404，或 400/422 且报错提到 model：模型不在该端点
 *   endpoint DNS/连接失败：地址写错或网络不通
 *   timeout 8 秒无响应
 *   http    其它 HTTP 错误（带响应摘要）
 *   empty   200 但没有 choices（可能不是 OpenAI 兼容端点）
 *
 * <p>同时提供 {@link #list(String, String)}：拉取 OpenAI 兼容的 {@code GET /models}
 * 模型目录，供设置页「拉取云端模型」快速添加。两类请求共用同一套超时、鉴权头与
 * 错误分类，仓库里仍然只有这一处模型端点 HTTP 实现（一致性门禁要求）。</p>
 */
public final class ModelValidator {

    private ModelValidator() {}

    public static final class Result {
        public final boolean ok;
        /** ok / auth / model / endpoint / timeout / http / empty */
        public final String code;
        public final String message;
        public final long latencyMs;

        Result(boolean ok, String code, String message, long latencyMs) {
            this.ok = ok;
            this.code = code;
            this.message = message;
            this.latencyMs = latencyMs;
        }
    }

    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 8000;

    public static Result check(String baseUrl, String apiKey, String model) {
        long t0 = System.currentTimeMillis();
        if (baseUrl == null || baseUrl.trim().length() == 0) {
            return new Result(false, "endpoint", "端点未填写", 0);
        }
        if (model == null || model.trim().length() == 0) {
            return new Result(false, "model", "模型未填写", 0);
        }
        String base = baseUrl.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        String url = base + "/chat/completions";

        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(CONNECT_TIMEOUT_MS);
            c.setReadTimeout(READ_TIMEOUT_MS);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            if (apiKey != null && apiKey.trim().length() > 0) {
                c.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
            }
            Map<String, Object> body = Json.obj();
            body.put("model", model.trim());
            body.put("max_tokens", Long.valueOf(1));
            body.put("stream", Boolean.FALSE);
            java.util.List<Object> msgs = Json.arr();
            Map<String, Object> m = Json.obj();
            m.put("role", "user");
            m.put("content", "ping");
            msgs.add(m);
            body.put("messages", msgs);
            byte[] bytes = Json.write(body).getBytes("UTF-8");
            c.setFixedLengthStreamingMode(bytes.length);
            OutputStream os = c.getOutputStream();
            os.write(bytes);
            os.close();

            int code = c.getResponseCode();
            String resp = readAll(c, code >= 400);
            long ms = System.currentTimeMillis() - t0;

            if (code == 200) {
                if (resp.length() == 0) {
                    return new Result(false, "empty", "空响应", ms);
                }
                Object v;
                try {
                    v = Json.read(resp);
                } catch (Throwable t) {
                    return new Result(false, "empty", "响应不是 JSON（可能不是 OpenAI 兼容端点）", ms);
                }
                if (v instanceof Map) {
                    Map<?, ?> o = (Map<?, ?>) v;
                    Object err = o.get("error");
                    if (err != null) {
                        return new Result(false, "model", "上游报错：" + brief(err), ms);
                    }
                    Object choices = o.get("choices");
                    if (choices instanceof java.util.List && !((java.util.List<?>) choices).isEmpty()) {
                        return new Result(true, "ok", "可用 · " + ms + "ms", ms);
                    }
                }
                return new Result(false, "empty", "200 但无 choices", ms);
            }
            if (code == 401 || code == 403) {
                return new Result(false, "auth", "密钥无效或被拒（" + code + "）", ms);
            }
            if (code == 404) {
                return new Result(false, "model", "模型或端点不存在（404）", ms);
            }
            if (code == 400 || code == 422) {
                String msg = brief(resp);
                boolean looksModel = msg.toLowerCase().contains("model");
                return new Result(false, looksModel ? "model" : "http",
                        "请求被拒（" + code + "）：" + msg, ms);
            }
            return new Result(false, "http", "HTTP " + code + "：" + brief(resp), ms);
        } catch (java.net.SocketTimeoutException e) {
            return new Result(false, "timeout", "超时（" + (READ_TIMEOUT_MS / 1000) + "s）",
                    System.currentTimeMillis() - t0);
        } catch (java.net.UnknownHostException e) {
            return new Result(false, "endpoint", "域名解析失败：" + e.getMessage(),
                    System.currentTimeMillis() - t0);
        } catch (Throwable e) {
            return new Result(false, "endpoint", "端点不可达：" + e.getMessage(),
                    System.currentTimeMillis() - t0);
        } finally {
            try { if (c != null) c.disconnect(); } catch (Throwable ignored) {}
        }
    }

    // ------------------------------------------------------------- 模型目录（GET /models）

    /** {@code GET {base}/models} 的结果；{@code models} 已去重排序，失败时为空。 */
    public static final class CatalogResult {
        public final boolean ok;
        /** ok / auth / endpoint / timeout / http / empty / format */
        public final String code;
        public final String message;
        public final java.util.List<String> models;

        CatalogResult(boolean ok, String code, String message, java.util.List<String> models) {
            this.ok = ok;
            this.code = code;
            this.message = message;
            this.models = models == null
                    ? java.util.Collections.<String>emptyList() : models;
        }
    }

    /** 一次最多带回多少条给 UI；超出的截断，不改变端点本身的事实。 */
    private static final int CATALOG_LIMIT = 500;

    /**
     * 拉取云端模型列表（OpenAI 兼容 {@code GET /models}）。
     *
     * <p>兼容三种返回：{@code {"data":[{"id":...}]}}、{@code {"models":[...]}}、
     * 直接是数组；元素可以是对象（取 id，其次 name）或字符串。</p>
     *
     * <p>baseUrl 写成域名根（不带 {@code /v1}）时，若 {@code /models} 返回 404/400
     * 会再试一次 {@code /v1/models}，避免用户为了拉列表还要改回已能用的地址。</p>
     */
    public static CatalogResult list(String baseUrl, String apiKey) {
        long t0 = System.currentTimeMillis();
        if (baseUrl == null || baseUrl.trim().length() == 0) {
            return new CatalogResult(false, "endpoint", "端点未填写", null);
        }
        String base = baseUrl.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (!(base.startsWith("http://") || base.startsWith("https://"))) {
            return new CatalogResult(false, "endpoint", "端点必须以 http:// 或 https:// 开头", null);
        }
        Fetch f = fetch(base + "/models", apiKey);
        if (f.error != null) {
            return new CatalogResult(false, f.errorCode, f.error, null);
        }
        if ((f.status == 404 || f.status == 400) && !base.endsWith("/v1")) {
            Fetch alt = fetch(base + "/v1/models", apiKey);
            if (alt.error == null && alt.status == 200) f = alt;
        }
        return parseCatalog(f.status, f.body, t0);
    }

    private static final class Fetch {
        int status;
        String body = "";
        /** 网络层失败原因；非 null 时 status/body 无意义。 */
        String error;
        String errorCode;
    }

    private static Fetch fetch(String url, String apiKey) {
        Fetch f = new Fetch();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(CONNECT_TIMEOUT_MS);
            c.setReadTimeout(READ_TIMEOUT_MS);
            c.setRequestMethod("GET");
            c.setRequestProperty("Accept", "application/json");
            if (apiKey != null && apiKey.trim().length() > 0) {
                c.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
            }
            f.status = c.getResponseCode();
            f.body = readAll(c, f.status >= 400);
            return f;
        } catch (java.net.SocketTimeoutException e) {
            f.errorCode = "timeout";
            f.error = "超时（" + (READ_TIMEOUT_MS / 1000) + "s）";
            return f;
        } catch (java.net.UnknownHostException e) {
            f.errorCode = "endpoint";
            f.error = "域名解析失败：" + e.getMessage();
            return f;
        } catch (Throwable e) {
            f.errorCode = "endpoint";
            f.error = "端点不可达：" + e.getMessage();
            return f;
        } finally {
            try { if (c != null) c.disconnect(); } catch (Throwable ignored) {}
        }
    }

    private static CatalogResult parseCatalog(int status, String resp, long t0) {
        long ms = System.currentTimeMillis() - t0;
        if (status == 401 || status == 403) {
            return new CatalogResult(false, "auth", "密钥无效或被拒（" + status + "）", null);
        }
        if (status == 404) {
            return new CatalogResult(false, "http", "端点没有 /models（404）", null);
        }
        if (status != 200) {
            return new CatalogResult(false, "http", "HTTP " + status + "：" + brief(resp), null);
        }
        if (resp == null || resp.trim().length() == 0) {
            return new CatalogResult(false, "empty", "空响应", null);
        }
        Object v;
        try {
            v = Json.read(resp);
        } catch (Throwable t) {
            return new CatalogResult(false, "format", "响应不是 JSON（可能不是 OpenAI 兼容端点）", null);
        }
        Object arr = null;
        String upstreamError = null;
        if (v instanceof Map) {
            Map<?, ?> o = (Map<?, ?>) v;
            Object err = o.get("error");
            if (err != null) upstreamError = brief(err);
            Object data = o.get("data");
            Object models = o.get("models");
            if (data instanceof java.util.List) arr = data;
            else if (models instanceof java.util.List) arr = models;
        } else if (v instanceof java.util.List) {
            arr = v;
        }
        if (!(arr instanceof java.util.List)) {
            if (upstreamError != null) {
                return new CatalogResult(false, "http", "上游报错：" + upstreamError, null);
            }
            return new CatalogResult(false, "format", "响应里没有 data / models 数组", null);
        }
        java.util.LinkedHashSet<String> unique = new java.util.LinkedHashSet<String>();
        for (Object item : (java.util.List<?>) arr) {
            String id = null;
            if (item instanceof Map) {
                Map<?, ?> o = (Map<?, ?>) item;
                Object raw = o.get("id");
                if (raw == null) raw = o.get("name");
                if (raw != null) id = String.valueOf(raw).trim();
            } else if (item instanceof String) {
                id = ((String) item).trim();
            }
            if (id == null || id.length() == 0 || id.length() > 200) continue;
            unique.add(id);
            if (unique.size() >= CATALOG_LIMIT) break;
        }
        if (unique.isEmpty()) {
            return new CatalogResult(false, "empty", "端点没有返回任何模型", null);
        }
        java.util.List<String> ids = new java.util.ArrayList<String>(unique);
        java.util.Collections.sort(ids);
        String suffix = ((java.util.List<?>) arr).size() > ids.size()
                ? "（已截断到 " + CATALOG_LIMIT + " 条）" : "";
        return new CatalogResult(true, "ok",
                "可用 · " + ids.size() + " 个模型 · " + ms + "ms" + suffix, ids);
    }

    private static String readAll(HttpURLConnection c, boolean errorStream) {
        try {
            InputStream in = errorStream ? c.getErrorStream() : c.getInputStream();
            if (in == null) return "";
            byte[] buf = new byte[8192];
            int n, off = 0;
            while (off < buf.length && (n = in.read(buf, off, buf.length - off)) > 0) off += n;
            in.close();
            return new String(buf, 0, off, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private static String brief(Object o) {
        String s = String.valueOf(o);
        return s.length() > 160 ? s.substring(0, 160) + "…" : s;
    }
}

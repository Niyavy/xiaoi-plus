package plus.xiaoi.module;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/** ModelValidator 测试：本地起 HTTP 桩，验证状态码与响应分类。 */
public final class ModelValidatorTest {

    private ModelValidatorTest() {}

    private static HttpServer srv;
    private static String base;

    public static int run() {
        try {
            srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            srv.createContext("/ok/chat/completions", fixed(200,
                    "{\"choices\":[{\"message\":{\"content\":\"pong\"}}]}"));
            srv.createContext("/auth/chat/completions", fixed(401, "{\"error\":\"bad key\"}"));
            srv.createContext("/notfound/chat/completions", fixed(404, "{\"error\":\"no model\"}"));
            srv.createContext("/badmodel/chat/completions", fixed(400, "{\"error\":\"model not found\"}"));
            srv.createContext("/empty/chat/completions", fixed(200, "{}"));
            srv.createContext("/html/chat/completions", fixed(200, "<html>not json</html>"));
            // 模型目录：OpenAI 兼容 GET /models 的四种返回形态 + 失败分类
            srv.createContext("/cat/models", fixed(200,
                    "{\"object\":\"list\",\"data\":[{\"id\":\"b-model\"},{\"id\":\"a-model\"},{\"id\":\"a-model\"}]}"));
            srv.createContext("/catmodels/models", fixed(200, "{\"models\":[\"x-model\"]}"));
            srv.createContext("/arr/models", fixed(200, "[\"p-model\",\"q-model\"]"));
            srv.createContext("/unauth/models", fixed(401, "{\"error\":\"bad key\"}"));
            srv.createContext("/noend/models", fixed(404, "{\"error\":\"not found\"}"));
            srv.createContext("/fallback/v1/models", fixed(200, "{\"data\":[{\"id\":\"only-here\"}]}"));
            srv.start();
            base = "http://127.0.0.1:" + srv.getAddress().getPort();

            ModelValidator.Result r = ModelValidator.check(base + "/ok", "sk-x", "m");
            eq("ok code", "ok", r.code);
            ok("ok isOk", r.ok);
            ok("ok latency", r.latencyMs >= 0);

            r = ModelValidator.check(base + "/auth", "sk-x", "m");
            eq("auth code", "auth", r.code);
            ok("auth not ok", !r.ok);

            r = ModelValidator.check(base + "/notfound", "sk-x", "m");
            eq("404 model", "model", r.code);

            r = ModelValidator.check(base + "/badmodel", "sk-x", "m");
            eq("400 model hint", "model", r.code);

            r = ModelValidator.check(base + "/empty", "sk-x", "m");
            eq("200 no choices", "empty", r.code);

            r = ModelValidator.check(base + "/html", "sk-x", "m");
            eq("non-json body", "empty", r.code);

            // 不可达端口（连接拒绝）→ endpoint
            r = ModelValidator.check("http://127.0.0.1:1", "sk-x", "m");
            eq("unreachable", "endpoint", r.code);

            // 空参数
            eq("empty baseUrl", "endpoint", ModelValidator.check("", "k", "m").code);
            eq("empty model", "model", ModelValidator.check(base + "/ok", "k", "").code);

            // ---- 模型目录 GET /models
            ModelValidator.CatalogResult c = ModelValidator.list(base + "/cat", "sk-x");
            ok("catalog ok", c.ok);
            eq("catalog 去重后条数", 2, Integer.valueOf(c.models.size()));
            eq("catalog 排序第一", "a-model", c.models.get(0));
            eq("catalog 排序第二", "b-model", c.models.get(1));

            c = ModelValidator.list(base + "/catmodels", "sk-x");
            ok("catalog models 字段", c.ok && c.models.size() == 1 && "x-model".equals(c.models.get(0)));

            c = ModelValidator.list(base + "/arr", "sk-x");
            ok("catalog 顶层数组", c.ok && c.models.size() == 2);

            eq("catalog 401", "auth", ModelValidator.list(base + "/unauth", "sk-x").code);
            eq("catalog 404", "http", ModelValidator.list(base + "/noend", "sk-x").code);

            // baseUrl 写成域名根：/models 404 后回退 /v1/models
            c = ModelValidator.list(base + "/fallback", "sk-x");
            ok("catalog /v1 回退", c.ok && c.models.size() == 1 && "only-here".equals(c.models.get(0)));

            eq("catalog unreachable", "endpoint",
                    ModelValidator.list("http://127.0.0.1:1", "sk-x").code);
            eq("catalog empty base", "endpoint", ModelValidator.list("", "sk-x").code);
        } catch (Throwable t) {
            T.ok("ModelValidatorTest 异常: " + t, false);
        } finally {
            try { if (srv != null) srv.stop(0); } catch (Throwable ignored) {}
        }
        return T.report("ModelValidatorTest");
    }

    private static HttpHandler fixed(final int code, final String body) {
        return new HttpHandler() {
            public void handle(HttpExchange ex) {
                try {
                    byte[] b = body.getBytes(StandardCharsets.UTF_8);
                    ex.getResponseHeaders().set("Content-Type", "application/json");
                    ex.sendResponseHeaders(code, b.length);
                    OutputStream os = ex.getResponseBody();
                    os.write(b);
                    os.close();
                } catch (Throwable ignored) {
                }
            }
        };
    }

    private static void ok(String n, boolean c) { T.ok(n, c); }
    private static void eq(String n, Object e, Object a) { T.eq(n, e, a); }
}

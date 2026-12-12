package plus.xiaoi.module.application.runtime;

import java.util.List;

/**
 * 模型目录端口：拉取 OpenAI 兼容端点的 {@code GET /models}。
 *
 * <p>与 {@link ModelProbe} 同源：UI 需要「这个端点到底有哪些模型」，但
 * {@code :ui} 不该认识 infra 的 HTTP 实现。实现只在 {@code :platform}
 * 装配（复用 {@code ModelValidator}，HTTP 客户端仍只有一处），
 * {@code :ui} 只看到本接口与结果对象。</p>
 */
public interface ModelCatalog {

    final class Result {
        public final boolean ok;
        /** ok / auth / endpoint / timeout / http / empty / format */
        public final String code;
        public final String message;
        /** 已去重排序的模型 id；失败时为空列表，绝不为 null。 */
        public final List<String> models;

        public Result(boolean ok, String code, String message, List<String> models) {
            this.ok = ok;
            this.code = code == null ? "" : code;
            this.message = message == null ? "" : message;
            this.models = models == null
                    ? java.util.Collections.<String>emptyList()
                    : java.util.Collections.unmodifiableList(models);
        }
    }

    Result list(String baseUrl, String apiKey);
}

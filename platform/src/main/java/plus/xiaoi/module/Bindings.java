package plus.xiaoi.module;

/**
 * 混淆名绑定表：R8 每版都会重排短名，所以类名按 {@code versionName} 选，而不是写死一份。
 *
 * <p>放在 :platform 而不是 :app，是因为 app 壳有行数上限（见 scripts/check-consistency.sh），
 * 而这张表是被小爱版本数量线性推高的纯数据，不属于入口壳。</p>
 *
 * <p>8.3.50 的实测证据（{@code com.miui.voiceassist} 8.3.50.9319 / 508003050，dex 038）：</p>
 * <ul>
 *   <li>{@code fn.a} —— 16 参构造的模型配置对象，含 {@code getBaseUrl} / {@code getApiKey} /
 *       {@code getModel} / {@code getModelProviderId} / {@code getSystemPrompt} / {@code getSendTopP}，
 *       全部 public final（8.2.70 的 {@code sm.a}）</li>
 *   <li>{@code fn.f} —— 模型能力描述，含 {@code getSupportsVision()Z}（8.2.70 的 {@code sm.f}）</li>
 *   <li>{@code dn.j} —— Responses 客户端，含 {@code buildResponsesRequest$llm_client} 与
 *       {@code streamCompletion}（8.2.70 的 {@code qm.j}）</li>
 *   <li>{@code dn.i} —— chat/completions 客户端，含 {@code buildOpenAIRequest$llm_client}（8.2.70 的 {@code qm.i}）</li>
 *   <li>{@code dn.b} —— Anthropic 客户端，含 {@code buildAnthropicRequest}（8.2.70 的 {@code qm.b}）</li>
 *   <li>{@code ck.d0} —— agent 运行态，含 {@code getResolvedSystemPrompt}（8.2.70 的 {@code rj.d0}）</li>
 *   <li>{@code fn.b$c} / {@code fn.b$d} —— 单 {@code String a} 字段的 delta 文本事件（8.2.70 的 {@code sm.b$c/d}）</li>
 * </ul>
 *
 * <p>8.3.50 里官方客户端（8.2.70 的 {@code um.h}）已无 {@code streamCompletion}，
 * {@code official} 为 {@code null} 时只跳过"官方调用量"这一项统计，不影响重定向。</p>
 *
 * <p>注意：8.3.50 里旧的 {@code sm.*} / {@code qm.*} 短名仍然存在，但已经是别的类
 * （{@code sm.a} 是工具定义、{@code qm.j} 是 Dagger 工厂），按名字猜会静默挂错对象。
 * 定位只认语义特征：构造器参数个数、getter 名、{@code build*Request$llm_client} 后缀、
 * {@code X-Model-Provider-Id} 字符串引用。</p>
 */
public final class Bindings {

    /** 模型配置对象（端点 / 密钥 / 模型 / provider 标识 / system 提示词）。 */
    public final String config;
    /** 模型能力（getSupportsVision）。 */
    public final String vision;
    /** Responses 请求构造 + 流式客户端。 */
    public final String responses;
    /** chat/completions 请求构造 + 流式客户端。 */
    public final String chat;
    /** Anthropic 请求构造 + 流式客户端。 */
    public final String anthropic;
    /** 官方（Taiyi）流式客户端；该版本没有时可为 null。 */
    public final String official;
    /** 系统提示词的第二个出口（getResolvedSystemPrompt）。 */
    public final String promptExtra;
    /** chat delta 文本事件类。 */
    public final String deltaChat;
    /** Responses 首段文本事件类。 */
    public final String deltaResponses;

    private Bindings(String config, String vision, String responses, String chat, String anthropic,
                     String official, String promptExtra, String deltaChat, String deltaResponses) {
        this.config = config;
        this.vision = vision;
        this.responses = responses;
        this.chat = chat;
        this.anthropic = anthropic;
        this.official = official;
        this.promptExtra = promptExtra;
        this.deltaChat = deltaChat;
        this.deltaResponses = deltaResponses;
    }

    /** 按 {@code versionName} 选绑定；未知版本（早期加载）按最新已验证版本走。 */
    public static Bindings of(String version) {
        if ("8.3.50.9319".equals(version)) {
            return new Bindings("fn.a", "fn.f", "dn.j", "dn.i", "dn.b",
                    null, "ck.d0", "fn.b$c", "fn.b$d");
        }
        // 8.2.65 与 8.2.70 共用同一套绑定（8.2.70 起才多出视觉与统计，类名未变）。
        return new Bindings("sm.a", "sm.f", "qm.j", "qm.i", "qm.b",
                "um.h", "rj.d0", "sm.b$c", "sm.b$d");
    }
}

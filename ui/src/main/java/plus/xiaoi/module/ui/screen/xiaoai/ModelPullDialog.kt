package plus.xiaoi.module.ui.screen.xiaoai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import plus.xiaoi.module.ui.components.XiaoiButton
import plus.xiaoi.module.ui.components.XiaoiButtonStyle
import plus.xiaoi.module.ui.components.XiaoiTextField
import plus.xiaoi.module.ui.components.XiaoiTextButton
import plus.xiaoi.module.ui.theme.XiaoiTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.window.WindowDialog

/**
 * 云端模型勾选弹窗：把 `GET /models` 的结果变成「快速添加」。
 *
 * - 只列**当前服务商还没有**的模型；已添加的不出现（重复添加无意义）。
 * - 勾选状态是本地 UI 状态，取消不改草稿；确认后由调用方批量写入草稿。
 * - 模型可能上百个：固定高度 + 滚动 + 关键字筛选，避免撑爆弹窗。
 */
@Composable
internal fun ModelPullDialog(
    pull: PullUi,
    existing: Set<String>,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    if (!pull.show) return
    val colors = XiaoiTheme.colors
    // 列表换了（重新拉取/换服务商）就重置筛选与勾选，旧勾选不能带到新结果上。
    var query by remember(pull.models) { mutableStateOf("") }
    var selected by remember(pull.models) { mutableStateOf(emptySet<String>()) }

    val fresh = pull.models.filter { it !in existing }
    val visible = when {
        query.isBlank() -> fresh
        else -> fresh.filter { it.contains(query.trim(), ignoreCase = true) }
    }
    // 确认时按端点返回顺序提交，去重交给状态持有者。
    val chosen = pull.models.filter { it in selected }

    WindowDialog(
        show = pull.show,
        title = "从云端添加模型",
        titleColor = colors.text,
        summary = pull.message.ifEmpty { "选择要添加的模型，确认后写入草稿" },
        summaryColor = if (pull.running || pull.ok) colors.textSecondary else colors.error,
        backgroundColor = colors.surface2,
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth()) {
            when {
                pull.running -> Text(
                    "正在读取模型列表…",
                    color = colors.textSecondary,
                    style = XiaoiTheme.typography.body,
                )

                !pull.ok -> {
                    Text(
                        pull.message.ifEmpty { "拉取失败" },
                        color = colors.error,
                        style = XiaoiTheme.typography.body,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        XiaoiButton(
                            text = "重试",
                            style = XiaoiButtonStyle.SECONDARY,
                            onClick = onRetry,
                        )
                        Spacer(Modifier.width(8.dp))
                        XiaoiTextButton(text = "关闭", onClick = onDismiss)
                    }
                }

                fresh.isEmpty() -> {
                    Text(
                        "云端返回的模型都已在列表里，无需重复添加。",
                        color = colors.textHint,
                        style = XiaoiTheme.typography.body,
                    )
                    Spacer(Modifier.height(12.dp))
                    XiaoiButton(
                        text = "知道了",
                        style = XiaoiButtonStyle.SECONDARY,
                        onClick = onDismiss,
                    )
                }

                else -> {
                    XiaoiTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = "筛选",
                        placeholder = "筛选模型，如 chat / glm",
                    )
                    Spacer(Modifier.height(8.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        if (visible.isEmpty()) {
                            Text(
                                "没有匹配「${query.trim()}」的模型",
                                color = colors.textHint,
                                style = XiaoiTheme.typography.caption,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                        visible.forEach { id ->
                            val checked = id in selected
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selected = if (checked) selected - id else selected + id
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    id,
                                    color = colors.text,
                                    style = XiaoiTheme.typography.body,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (checked) "✓ 已选" else "选择",
                                    color = if (checked) colors.primary else colors.textHint,
                                    style = XiaoiTheme.typography.caption,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            XiaoiTextButton(
                                text = "全选",
                                onClick = { selected = visible.toSet() },
                            )
                            Spacer(Modifier.width(4.dp))
                            XiaoiTextButton(
                                text = "清空",
                                onClick = { selected = emptySet() },
                            )
                        }
                        Text(
                            "可选 ${fresh.size} 个",
                            color = colors.textHint,
                            style = XiaoiTheme.typography.caption,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End,
                    ) {
                        XiaoiTextButton(text = "取消", onClick = onDismiss)
                        Spacer(Modifier.width(8.dp))
                        XiaoiButton(
                            text = if (chosen.isEmpty()) "添加" else "添加 ${chosen.size} 个",
                            enabled = chosen.isNotEmpty(),
                            onClick = { onConfirm(chosen) },
                        )
                    }
                }
            }
        }
    }
}

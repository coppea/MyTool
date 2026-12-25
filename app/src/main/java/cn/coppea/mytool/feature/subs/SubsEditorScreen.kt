package cn.coppea.mytool.feature.subs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.MochiIconTileShape
import cn.coppea.mytool.core.ui.MochiPalette
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.basic.MochiStepper
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListPickerRow
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.mochiListDivider
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.picker.MochiColorWell
import ui.feice.mochi.picker.MochiDateField
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.mochiBorder
import ui.feice.mochi.theme.MochiTheme
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

private val PaletteColors: List<Color> = SubsCalculator.PALETTE.map(MochiPalette::parseHex)

private data class DraftField(
    val uid: Long,
    val k: String,
    val v: String,
)

private val FIELD_KEY_PRESETS: List<String> = listOf("闲鱼", "微信", "TG", "NodeSeek", "设备", "说明")

@Composable
fun SubsEditorScreen(
    store: SubsStore,
    itemId: String?,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onDone: () -> Unit,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val existing = remember(itemId, state.items) {
        itemId?.let { id -> state.items.firstOrNull { it.id == id } }
    }
    val isNew = existing == null

    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var priceText by remember(existing?.id) {
        mutableStateOf(
            if (existing == null) "" else formatEditablePrice(existing.price),
        )
    }
    var directionIdx by remember(existing?.id) {
        mutableIntStateOf(
            if (SubsDirection.fromWire(existing?.direction) == SubsDirection.INCOME) 1 else 0,
        )
    }
    var kindIdx by remember(existing?.id) {
        mutableIntStateOf(SubsKind.entries.indexOf(SubsKind.fromWire(existing?.kind)).coerceAtLeast(0))
    }
    var once by remember(existing?.id) { mutableStateOf(existing?.once ?: false) }
    var every by remember(existing?.id) { mutableIntStateOf(existing?.every?.coerceIn(1, 3650) ?: 1) }
    var unitIdx by remember(existing?.id) {
        mutableIntStateOf(SubsCalculator.unitIndexForEditor(existing?.unit))
    }
    var autoRenew by remember(existing?.id) { mutableStateOf(existing?.autoRenew ?: false) }

    val defaultNext = remember(existing?.id) {
        existing?.let { SubsCalculator.parseYmd(it.nextAt) } ?: LocalDate.now().plusMonths(1)
    }
    var nextDate by remember(existing?.id) { mutableStateOf(SubsCalculator.toMochiDate(defaultNext)) }

    var hasStartDate by remember(existing?.id) { mutableStateOf(!existing?.startAt.isNullOrBlank()) }
    val defaultStart = remember(existing?.id) {
        existing?.let { SubsCalculator.parseYmd(it.startAt) } ?: LocalDate.now()
    }
    var startDate by remember(existing?.id) { mutableStateOf(SubsCalculator.toMochiDate(defaultStart)) }

    var selectedIcon by remember(existing?.id) {
        mutableStateOf(SubsIcons.normalizeKey(existing?.icon).orEmpty())
    }
    var customColorHex by remember(existing?.id) { mutableStateOf(existing?.color.orEmpty()) }
    var nextFieldUid by remember(existing?.id) {
        mutableLongStateOf((existing?.fields?.size ?: 0).toLong() + 1L)
    }
    var fields by remember(existing?.id) {
        mutableStateOf(
            existing?.fields.orEmpty().mapIndexed { idx, f ->
                DraftField(uid = idx.toLong() + 1L, k = f.k, v = f.v)
            },
        )
    }

    var hasRateChange by remember(existing?.id) {
        mutableStateOf(!existing?.rateUntil.isNullOrBlank() || existing?.nextPrice != null)
    }
    val defaultRateUntil = remember(existing?.id) {
        existing?.let { SubsCalculator.parseYmd(it.rateUntil) } ?: LocalDate.now().plusYears(1)
    }
    var rateUntilDate by remember(existing?.id) { mutableStateOf(SubsCalculator.toMochiDate(defaultRateUntil)) }
    var nextPriceText by remember(existing?.id) {
        mutableStateOf(existing?.nextPrice?.let(::formatEditablePrice).orEmpty())
    }

    var errorText by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    val isDark = MochiTheme.colorScheme.isDark
    val colorSheetState = rememberMochiSheetState()
    val effectiveColor = remember(customColorHex, existing?.id, isDark) {
        MochiPalette.resolveHex(customColorHex.ifBlank { SubsCalculator.PALETTE[0] }, isDark)
    }
    val previewIconKey = remember(selectedIcon, name, kindIdx) {
        selectedIcon.ifBlank {
            SubsIcons.inferFromName(name) ?: SubsIcons.defaultForKind(SubsKind.entries[kindIdx].wire)
        }
    }

    val nextYmd = SubsCalculator.formatYmd(SubsCalculator.fromMochiDate(nextDate))
    val startYmd = SubsCalculator.formatYmd(SubsCalculator.fromMochiDate(startDate))
    val rateUntilYmd = SubsCalculator.formatYmd(SubsCalculator.fromMochiDate(rateUntilDate))

    fun addPresetField(presetKey: String) {
        val last = fields.lastOrNull()
        if (last != null && last.k.isBlank() && last.v.isBlank()) {
            fields = fields.dropLast(1) + last.copy(k = presetKey)
        } else if (fields.size < SubsCalculator.MAX_FIELDS) {
            fields = fields + DraftField(uid = nextFieldUid++, k = presetKey, v = "")
        }
        errorText = null
    }

    fun save() {
        if (state.saving) return
        val price = if (priceText.isBlank()) {
            0.0
        } else {
            priceText.trim().toDoubleOrNull() ?: run {
                errorText = "请输入合法金额"
                return
            }
        }
        val parsedNextPrice = if (!once && hasRateChange && nextPriceText.isNotBlank()) {
            nextPriceText.trim().toDoubleOrNull() ?: run {
                errorText = "请输入合法的下期金额"
                return
            }
        } else {
            null
        }

        val parsedFields = mutableListOf<SubsField>()
        fields.forEachIndexed { idx, f ->
            if (f.k.isBlank() && f.v.isBlank()) return@forEachIndexed
            if (f.k.isBlank() || f.v.isBlank()) {
                errorText = "请补全第 ${idx + 1} 项的字段名和内容"
                return
            }
            parsedFields.add(SubsField(k = f.k.trim(), v = f.v.trim()))
        }

        val draft = SubsItem(
            id = existing?.id ?: ("s_" + UUID.randomUUID().toString().replace("-", "").take(12)),
            name = name,
            kind = SubsKind.entries[kindIdx].wire,
            direction = if (directionIdx == 1) SubsDirection.INCOME.wire else SubsDirection.EXPENSE.wire,
            price = price,
            every = every,
            unit = SubsUnit.entries[unitIdx].wire,
            once = once,
            startAt = if (once && hasStartDate) startYmd else "",
            nextAt = nextYmd,
            fields = parsedFields,
            avatar = existing?.avatar.orEmpty(),
            color = customColorHex,
            rateFrom = existing?.rateFrom.orEmpty(),
            rateUntil = if (!once && hasRateChange) rateUntilYmd else "",
            nextPrice = parsedNextPrice,
            autoRenew = if (once) false else autoRenew,
            icon = selectedIcon.ifBlank {
                existing?.icon.orEmpty()
                    .trim()
                    .lowercase(Locale.ROOT)
                    .takeIf { SubsIcons.normalizeKey(it) == null && SubsIcons.ICON_RE.matches(it) }
                    .orEmpty()
            },
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
        )

        scope.launch {
            store.upsert(draft)
                .onSuccess {
                    errorText = null
                    toast.show(if (isNew) "已添加订阅" else "已保存修改")
                    onDone()
                }
                .onFailure { err ->
                    errorText = err.message ?: "保存失败"
                }
        }
    }

    ui.feice.mochi.navigation.MochiCompactTitleScaffold(
        title = if (isNew) "新建订阅" else "编辑订阅",
        navigationIcon = { MochiBackButton(history = backTitle) },
        actions = {
            MochiBarButton(
                text = if (state.saving) "保存中" else "保存",
                onClick = ::save,
                enabled = !state.saving,
                navId = "subs.save",
            )
        },
    ) {
        if (!errorText.isNullOrBlank()) {
            Text(
                text = errorText.orEmpty(),
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        MochiListSection(header = "基本信息") {
            MochiListTextFieldRow(
                label = "名称",
                value = name,
                onValueChange = {
                    name = it
                    errorText = null
                },
                placeholder = "例如：云服务 / 视频会员",
            )
            MochiListTextFieldRow(
                label = "金额",
                value = priceText,
                onValueChange = {
                    priceText = it
                    errorText = null
                },
                placeholder = "0 表示免费",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            MochiListRow(
                title = "收支方向",
                trailing = {
                    MochiSegmentedControl(
                        selectedIndex = directionIdx,
                        onSelect = { directionIdx = it },
                        items = persistentListOf("支出", "收入"),
                        behavior = MochiSegmentedDefaults.behavior(height = 32.dp),
                    )
                },
            )
            MochiListPickerRow(
                title = "分类",
                options = SubsKind.entries.map { it.label }.toImmutableList(),
                selectedIndex = kindIdx,
                onSelect = { kindIdx = it },
            )
        }

        MochiListSection(header = "周期与日期") {
            MochiListRow(
                title = "计费方式",
                trailing = {
                    MochiSegmentedControl(
                        selectedIndex = if (once) 1 else 0,
                        onSelect = { once = it == 1 },
                        items = persistentListOf("循环", "单次"),
                        behavior = MochiSegmentedDefaults.behavior(height = 32.dp),
                    )
                },
            )
            if (!once) {
                MochiListRow(
                    title = "每几期",
                    trailing = {
                        MochiStepper(
                            value = every,
                            onValueChange = { every = it },
                            range = 1..3650,
                        )
                    },
                )
                MochiListPickerRow(
                    title = "单位",
                    options = SubsUnit.entries.map { it.label }.toImmutableList(),
                    selectedIndex = unitIdx,
                    onSelect = { unitIdx = it },
                )
                MochiListRow(
                    title = "自动续费",
                    subtitle = "到期后打开应用时自动顺延",
                    trailing = {
                        MochiSwitch(
                            checked = autoRenew,
                            onCheckedChange = { autoRenew = it },
                        )
                    },
                )
            }
            MochiListRow(
                title = if (once) "到期日期" else "下次日期",
                subtitle = SubsCalculator.dateHint(nextYmd).ifBlank { null },
                trailing = {
                    MochiDateField(
                        date = nextDate,
                        onDateChange = {
                            nextDate = it
                            errorText = null
                        },
                    )
                },
            )
            if (once) {
                MochiListRow(
                    title = "记录开始日期",
                    subtitle = "用于按总天数摊销月均",
                    trailing = {
                        MochiSwitch(
                            checked = hasStartDate,
                            onCheckedChange = { hasStartDate = it },
                        )
                    },
                )
                if (hasStartDate) {
                    MochiListRow(
                        title = "开始日期",
                        subtitle = SubsCalculator.dateHint(startYmd).ifBlank { null },
                        trailing = {
                            MochiDateField(
                                date = startDate,
                                onDateChange = {
                                    startDate = it
                                    errorText = null
                                },
                            )
                        },
                    )
                }
            }
        }

        if (!once) {
            MochiListSection(
                header = "调价预告",
                footer = "适用于按月/年扣费但提前知道未来调整价格的订阅。",
            ) {
                MochiListRow(
                    title = "启用调价预告",
                    trailing = {
                        MochiSwitch(
                            checked = hasRateChange,
                            onCheckedChange = { hasRateChange = it },
                        )
                    },
                )
                if (hasRateChange) {
                    MochiListRow(
                        title = "调价日期",
                        trailing = {
                            MochiDateField(
                                date = rateUntilDate,
                                onDateChange = { rateUntilDate = it },
                            )
                        },
                    )
                    MochiListTextFieldRow(
                        label = "下期金额",
                        value = nextPriceText,
                        onValueChange = {
                            nextPriceText = it
                            errorText = null
                        },
                        placeholder = "可选，须大于 0",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
            }
        }

        MochiListSection(header = "外观") {
            MochiListRow(
                title = "主题色",
                subtitle = customColorHex.ifBlank { "自动分配" },
                onClick = if (customColorHex.isNotBlank()) ({ customColorHex = "" }) else null,
                trailing = {
                    MochiColorWell(
                        state = colorSheetState,
                        color = effectiveColor,
                        onColorChange = { color ->
                            customColorHex = colorToHex(color)
                        },
                        title = "主题色",
                        supportsAlpha = false,
                        presets = PaletteColors,
                    )
                },
            )
            MochiListRow(
                title = "图标",
                subtitle = if (selectedIcon.isBlank()) {
                    "自动匹配 · ${SubsIcons.labelFor(previewIconKey) ?: "默认"}"
                } else {
                    "已选 · ${SubsIcons.labelFor(selectedIcon) ?: selectedIcon}"
                },
                leadingStyle = MochiListLeadingStyle.Tile,
                leadingSize = 38.dp,
                leading = {
                    SubsIconTile(
                        iconKey = previewIconKey,
                        accent = effectiveColor,
                        size = 38.dp,
                        iconSize = 19.dp,
                    )
                },
                trailing = if (selectedIcon.isNotBlank()) {
                    {
                        val cs = MochiTheme.colorScheme
                        Box(
                            modifier = Modifier
                                .clip(MochiCapsule)
                                .background(cs.surfaceVariant.copy(alpha = if (cs.isDark) 0.55f else 0.75f))
                                .clickable { selectedIcon = "" }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "自动",
                                style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Medium),
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    null
                },
            )
            SubsIconPickerGrid(
                selectedIcon = selectedIcon,
                autoIcon = previewIconKey,
                accent = effectiveColor,
                onSelect = { key ->
                    selectedIcon = if (selectedIcon == key) "" else key
                },
            )
        }

        if (fields.size < SubsCalculator.MAX_FIELDS) {
            MochiChipGroup(
                contentPadding = PaddingValues(0.dp),
                bleed = 16.dp,
            ) {
                FIELD_KEY_PRESETS.forEach { preset ->
                    MochiChip(
                        label = "+ $preset",
                        selected = false,
                        onClick = { addPresetField(preset) },
                    )
                }
            }
        }

        MochiListSection(
            header = "自定义字段",
            footer = "内容以 http:// 或 https:// 开头时在详情页可直接打开，其余内容点击即可复制。",
        ) {
            fields.forEachIndexed { index, field ->
                MochiListRow(
                    title = "字段 ${index + 1}",
                    trailing = {
                        Text(
                            text = "删除",
                            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Medium),
                            color = MochiTheme.colorScheme.error,
                            modifier = Modifier
                                .clickable {
                                    fields = fields.filterNot { it.uid == field.uid }
                                    errorText = null
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    },
                )
                MochiListTextFieldRow(
                    label = "字段名",
                    value = field.k,
                    onValueChange = { next ->
                        fields = fields.map { if (it.uid == field.uid) it.copy(k = next) else it }
                        errorText = null
                    },
                    placeholder = "如：闲鱼 / 微信 / TG / 链接",
                )
                MochiListTextFieldRow(
                    label = "内容",
                    value = field.v,
                    onValueChange = { next ->
                        fields = fields.map { if (it.uid == field.uid) it.copy(v = next) else it }
                        errorText = null
                    },
                    placeholder = "微信号、闲鱼号、链接或说明",
                )
            }
            if (fields.size < SubsCalculator.MAX_FIELDS) {
                MochiListButton(
                    text = "添加字段",
                    centered = true,
                    onClick = {
                        fields = fields + DraftField(uid = nextFieldUid++, k = "", v = "")
                        errorText = null
                    },
                )
            }
        }

        if (!isNew) {
            MochiListSection {
                MochiListButton(
                    text = "删除此订阅",
                    destructive = true,
                    centered = true,
                    onClick = { confirmDelete = true },
                )
            }
        }
    }

    MochiDialog(
        visible = confirmDelete,
        onDismissRequest = { confirmDelete = false },
        title = "删除「${existing?.name.orEmpty()}」？",
        message = "删除后将同步到云端账本，且不可恢复。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                confirmDelete = false
            },
            MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                val id = existing?.id ?: return@MochiDialogAction
                confirmDelete = false
                scope.launch {
                    store.delete(id)
                        .onSuccess {
                            toast.show("已删除订阅")
                            onDone()
                        }
                        .onFailure { err ->
                            errorText = err.message ?: "删除失败"
                        }
                }
            },
        ),
    )
}

@Composable
private fun SubsIconPickerGrid(
    selectedIcon: String,
    autoIcon: String,
    accent: Color,
    onSelect: (String) -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val rows = remember { SubsIcons.CHOICES.chunked(6) }

    Column(
        modifier = Modifier
            .mochiListDivider(16.dp)
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                rowItems.forEach { choice ->
                    val isExplicit = choice.key == selectedIcon
                    val isAutoActive = selectedIcon.isBlank() && choice.key == autoIcon
                    val isActive = isExplicit || isAutoActive
                    val bg = if (isActive) {
                        accent.copy(alpha = if (cs.isDark) 0.22f else 0.12f)
                    } else {
                        cs.surfaceVariant.copy(alpha = if (cs.isDark) 0.35f else 0.45f)
                    }
                    val ringColor = when {
                        isExplicit -> accent
                        isAutoActive -> accent.copy(alpha = 0.45f)
                        else -> null
                    }

                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(MochiIconTileShape)
                            .background(bg)
                            .let { base ->
                                if (ringColor != null) {
                                    base.mochiBorder(1.5.dp, ringColor, MochiIconTileShape)
                                } else {
                                    base
                                }
                            }
                            .clickable { onSelect(choice.key) }
                            .semantics { contentDescription = choice.label },
                        contentAlignment = Alignment.Center,
                    ) {
                        SubsIconGlyph(
                            iconKey = choice.key,
                            size = 20.dp,
                            tint = if (isActive) accent else cs.onSurfaceVariant,
                        )
                    }
                }
                repeat(6 - rowItems.size) {
                    Spacer(Modifier.size(44.dp))
                }
            }
        }
    }
}

private fun formatEditablePrice(price: Double): String {
    val rounded = SubsCalculator.round2(price)
    return if (rounded % 1.0 == 0.0) {
        rounded.toLong().toString()
    } else {
        String.format(Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
    }
}

private fun colorToHex(color: Color): String {
    val rgb = color.toArgb() and 0xFFFFFF
    return String.format(Locale.US, "#%06x", rgb)
}

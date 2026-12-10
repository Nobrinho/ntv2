package com.ntv2.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

/**
 * Campo de texto de uma linha que funciona no controle remoto. No controle remoto (TV) focar o campo abria o teclado na hora e o teclado prendia o
 * D-pad, sem como descer para o resto da tela. Ali o campo vira um "botão": ↑/↓ passam por ele, OK abre
 * a edição (e o teclado) e ✓ do teclado ou Voltar encerram, devolvendo o foco ao campo. No toque, igual.
 */
@Composable
fun DpadTextField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    keyboardType: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
    /** OK/✓ do teclado (ex.: buscar). O campo já sai da edição sozinho. */
    onDone: () -> Unit = {},
    trailing: (@Composable () -> Unit)? = null
) {
    val dpad = rememberAdaptiveLayoutInfo().isTv
    var fieldFocused by remember { mutableStateOf(false) }
    var boxFocused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val box = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(editing) { if (editing) runCatching { field.requestFocus() } }
    fun stopEditing() {
        editing = false
        runCatching { box.requestFocus() }
    }
    val highlighted = fieldFocused || boxFocused
    Row(
        modifier
            .fillMaxWidth()
            .height(50.dp)
            .then(
                if (dpad) Modifier
                    .focusRequester(box)
                    .onFocusChanged { boxFocused = it.isFocused }
                    .onKeyEvent { e ->
                        val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                        if (ok && !editing && e.type == KeyEventType.KeyDown) { editing = true; true } else false
                    }
                    .focusable()
                else Modifier
            )
            .clip(BrandShapes.Field)
            .background(BrandColors.Surface)
            .border(if (highlighted) 1.5.dp else 1.dp, if (highlighted) BrandColors.Accent else BrandColors.BorderSubtle, BrandShapes.Field)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, style = NbrType.BodyLarge.copy(fontSize = 16.sp), color = BrandColors.TextMuted)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = NbrType.BodyLarge.copy(fontSize = 16.sp, color = BrandColors.TextPrimary),
                cursorBrush = SolidColor(BrandColors.Accent),
                keyboardOptions = KeyboardOptions(
                    capitalization = capitalization,
                    keyboardType = keyboardType,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = {
                    if (dpad) stopEditing() else focusManager.clearFocus()
                    onDone()
                }),
                modifier = Modifier.fillMaxWidth()
                    .focusRequester(field)
                    // Controle remoto: só recebe foco em edição (senão o D-pad cairia nele e abriria o teclado).
                    .focusProperties { canFocus = !dpad || editing }
                    .onFocusChanged {
                        fieldFocused = it.isFocused
                        if (!it.isFocused && editing) editing = false
                    }
                    // Numa linha só ↑/↓ não servem dentro do campo: saem para o item de cima/de baixo.
                    // Voltar (teclado já fechado) encerra a edição em vez de sair da tela.
                    .onPreviewKeyEvent { e ->
                        if (dpad && editing && e.key == Key.Back) {
                            if (e.type == KeyEventType.KeyUp) stopEditing()
                            return@onPreviewKeyEvent true
                        }
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionDown -> focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                            Key.DirectionUp -> focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
                            else -> false
                        }
                    }
            )
        }
        trailing?.invoke()
    }
}

package com.mochyy.mochymusic.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.constants.CrossfadeDurationKey
import com.mochyy.mochymusic.constants.CrossfadeEnabledKey
import com.mochyy.mochymusic.constants.CrossfadeGaplessKey
import com.mochyy.mochymusic.constants.CrossmixEngineKey
import com.mochyy.mochymusic.constants.CrossmixLength
import com.mochyy.mochymusic.constants.CrossmixLengthKey
import com.mochyy.mochymusic.constants.CrossmixMode
import com.mochyy.mochymusic.constants.CrossmixModeKey
import com.mochyy.mochymusic.constants.CrossmixStuntsKey
import com.mochyy.mochymusic.constants.CrossmixStyleAuto
import com.mochyy.mochymusic.constants.CrossmixStyleKey
import com.mochyy.mochymusic.constants.CrossmixTempoMatch
import com.mochyy.mochymusic.constants.CrossmixTempoMatchKey
import com.mochyy.mochymusic.constants.CrossmixTestToolsKey
import com.mochyy.mochymusic.constants.DefaultTransitionMode
import com.mochyy.mochymusic.constants.CrossmixAlwaysMixKey
import com.mochyy.mochymusic.crossmix.CrossmixStyle
import com.mochyy.mochymusic.crossmix.StyleUse
import com.mochyy.mochymusic.ui.component.CrossmixEngineIcon
import com.mochyy.mochymusic.ui.component.SettingsGroup
import com.mochyy.mochymusic.ui.component.SettingsGroupStyle
import com.mochyy.mochymusic.ui.component.SubSettingsScaffold
import com.mochyy.mochymusic.ui.component.indexOfEngine
import com.mochyy.mochymusic.ui.component.rememberCrossmixEngines
import com.mochyy.mochymusic.ui.screens.audiolab.LabCard
import com.mochyy.mochymusic.ui.screens.audiolab.LabCollapsible
import com.mochyy.mochymusic.ui.screens.audiolab.LabColors
import com.mochyy.mochymusic.ui.screens.audiolab.LabSegmented
import com.mochyy.mochymusic.ui.screens.audiolab.LabSelect
import com.mochyy.mochymusic.ui.screens.audiolab.LabSlider
import com.mochyy.mochymusic.ui.screens.audiolab.LabToggleRow
import com.mochyy.mochymusic.ui.screens.audiolab.ListenToAudio
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.utils.rememberEnumPreference
import com.mochyy.mochymusic.utils.rememberPreference
import kotlin.math.roundToInt

private val HeadingColor = Color.White.copy(alpha = 0.82f)

@Composable
fun CrossmixSettingsScreen(navController: NavController) {
    val (storedMode, onStoredModeChange) = rememberEnumPreference(
        CrossmixModeKey,
        defaultValue = DefaultTransitionMode,
    )
    ListenToAudio()

    SubSettingsScaffold(
        title = stringResource(R.string.transition_title),
        backLabel = stringResource(R.string.xmix_back),
        onBack = { navController.navigateUp() },
    ) {
        val enabled = storedMode != CrossmixMode.OFF
        LabCard(padding = 10.dp) {
            LabToggleRow(title = stringResource(R.string.swag_relay), checked = enabled,
                onCheckedChange = { onStoredModeChange(if (it) DefaultTransitionMode else CrossmixMode.OFF) })
            ControlHeading("Сведение по биту", "DJ начинает сведение заранее. Два трека звучат вместе 4–8 тактов. Проверка перемотает текущую песню к переходу и продолжит очередь.")
        }
        Spacer(Modifier.height(12.dp))
        if (enabled) SettingsGroup(style = SettingsGroupStyle.Grouped, items = crossmixTestItems())
        TransitionGuide()
        TransportFadeSection()
        Spacer(Modifier.height(120.dp))
    }
}

/** the soft heading over each group on the transition page */
@Composable
internal fun TransitionHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.2).sp,
        color = HeadingColor,
        modifier = modifier.padding(start = 4.dp, end = 16.dp, bottom = 10.dp),
    )
}

@Composable
private fun ControlHeading(title: String, detail: String? = null) {
    Column(Modifier.padding(horizontal = 6.dp)) {
        Text(title, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = LabColors.Primary)
        if (detail != null) Text(detail, fontFamily = InterFontFamily, fontSize = 12.sp, lineHeight = 15.sp, color = LabColors.Secondary)
    }
}

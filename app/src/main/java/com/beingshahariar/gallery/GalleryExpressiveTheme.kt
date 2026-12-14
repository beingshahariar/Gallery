package com.beingshahariar.gallery

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Single official expressive theme used by all public and protected Gallery screens. */
@Composable internal fun GalleryExpressiveTheme(colors:ColorScheme,content:@Composable ()->Unit){
    val shapes=remember{
        Shapes(
            extraSmall=RoundedCornerShape(8.dp),
            small=RoundedCornerShape(12.dp),
            medium=RoundedCornerShape(18.dp),
            large=RoundedCornerShape(24.dp),
            extraLarge=RoundedCornerShape(32.dp)
        )
    }
    val typography=remember{
        val base=Typography()
        base.copy(
            headlineSmall=base.headlineSmall.copy(fontWeight=FontWeight.SemiBold),
            titleLarge=base.titleLarge.copy(fontWeight=FontWeight.SemiBold),
            titleMedium=base.titleMedium.copy(fontWeight=FontWeight.Medium),
            labelLarge=base.labelLarge.copy(fontWeight=FontWeight.SemiBold)
        )
    }
    MaterialExpressiveTheme(colorScheme=colors,motionScheme=MotionScheme.expressive(),shapes=shapes,typography=typography,content=content)
}

/** Tint neutral surfaces from the actual system palette, not a fixed teal. */
internal fun galleryTonalColors(base:ColorScheme,dark:Boolean,amoled:Boolean):ColorScheme {
    val accent=base.primaryContainer
    fun tint(color:Color,amount:Float)=lerp(color,accent,amount)
    val background=if(amoled)Color.Black else tint(base.surface,if(dark).62f else .25f)
    return base.copy(
        background=background,
        surface=background,
        surfaceDim=tint(base.surfaceDim,if(dark).55f else .20f),
        surfaceBright=tint(base.surfaceBright,if(dark).55f else .25f),
        surfaceContainerLowest=tint(base.surfaceContainerLowest,if(dark).58f else .20f),
        surfaceContainerLow=tint(base.surfaceContainerLow,if(dark).64f else .28f),
        surfaceContainer=tint(base.surfaceContainer,if(dark).68f else .35f),
        surfaceContainerHigh=tint(base.surfaceContainerHigh,if(dark).70f else .42f),
        surfaceContainerHighest=tint(base.surfaceContainerHighest,if(dark).70f else .48f),
        surfaceVariant=tint(base.surfaceVariant,if(dark).50f else .24f)
    )
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun GalleryTopBar(title:@Composable ()->Unit,navigationIcon:@Composable ()->Unit={},actions:@Composable RowScope.()->Unit={},modifier:Modifier=Modifier){
    TopAppBar(title=title,navigationIcon=navigationIcon,actions=actions,
        modifier=modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=4.dp).clip(MaterialTheme.shapes.extraLarge),
        windowInsets=WindowInsets(0,0,0,0),
        colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.surfaceContainerHigh,titleContentColor=MaterialTheme.colorScheme.onSurface,navigationIconContentColor=MaterialTheme.colorScheme.onSurface,actionIconContentColor=MaterialTheme.colorScheme.onSurface))
}

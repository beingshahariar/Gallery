package com.beingshahariar.gallery

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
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
    MaterialExpressiveTheme(colorScheme=colors,motionScheme=MotionScheme.expressive(),shapes=shapes,typography=typography){
        CompositionLocalProvider(LocalGalleryAccent provides (colors.primary to colors.onPrimary)){content()}
    }
}

/** Shared full-strength wallpaper accent for selected navigation, summaries and viewer chrome. */
private val LocalGalleryAccent=compositionLocalOf<Pair<Color,Color>?>{null}
@Composable internal fun galleryTileColor():Color = LocalGalleryAccent.current?.first?:MaterialTheme.colorScheme.primary
@Composable internal fun galleryTileContentColor():Color = LocalGalleryAccent.current?.second?:MaterialTheme.colorScheme.onPrimary

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun GalleryTopBar(title:@Composable ()->Unit,navigationIcon:@Composable ()->Unit={},actions:@Composable RowScope.()->Unit={},modifier:Modifier=Modifier,accent:Boolean=false){
    val background=if(accent)galleryTileColor() else MaterialTheme.colorScheme.surfaceContainerHigh
    val foreground=if(accent)galleryTileContentColor() else MaterialTheme.colorScheme.onSurface
    TopAppBar(title=title,navigationIcon=navigationIcon,actions=actions,
        modifier=modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=4.dp).clip(MaterialTheme.shapes.extraLarge),
        windowInsets=WindowInsets(0,0,0,0),
        colors=TopAppBarDefaults.topAppBarColors(containerColor=background,scrolledContainerColor=background,titleContentColor=foreground,navigationIconContentColor=foreground,actionIconContentColor=foreground))
}

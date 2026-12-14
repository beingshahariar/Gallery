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

/** Local wallpaper-derived tile tint: never modifies the app canvas or global scheme. */
@Composable internal fun galleryTileColor(selected:Boolean=false):Color {
    val scheme=MaterialTheme.colorScheme
    return lerp(scheme.surfaceContainer,scheme.primaryContainer,if(selected).48f else .28f)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun GalleryTopBar(title:@Composable ()->Unit,navigationIcon:@Composable ()->Unit={},actions:@Composable RowScope.()->Unit={},modifier:Modifier=Modifier){
    TopAppBar(title=title,navigationIcon=navigationIcon,actions=actions,
        modifier=modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=4.dp).clip(MaterialTheme.shapes.extraLarge),
        windowInsets=WindowInsets(0,0,0,0),
        colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.surfaceContainerHigh,titleContentColor=MaterialTheme.colorScheme.onSurface,navigationIconContentColor=MaterialTheme.colorScheme.onSurface,actionIconContentColor=MaterialTheme.colorScheme.onSurface))
}

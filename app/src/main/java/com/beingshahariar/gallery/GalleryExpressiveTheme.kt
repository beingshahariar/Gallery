package com.beingshahariar.gallery

import androidx.compose.foundation.shape.RoundedCornerShape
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

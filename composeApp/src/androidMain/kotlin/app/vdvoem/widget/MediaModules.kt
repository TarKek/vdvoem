package app.vdvoem.widget

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.vdvoem.core.domain.module.*
import app.vdvoem.resources.*
import app.vdvoem.widget.drawing.DrawingScreen
import app.vdvoem.widget.photos.PhotoScreen

object DrawingModule : AppModule {
    override val manifest = ModuleManifest("core.drawing", Res.string.drawing_widget_label,
        Res.string.drawing_widget_description, ModuleCategory.TOGETHER, 74, true, scope = ModuleScope.MIXED)
    override val route = "drawing"
    override val icon = Icons.Filled.Draw
    @Composable override fun Screen(modifier: Modifier) = DrawingScreen(modifier)
}

object PhotoModule : AppModule {
    override val manifest = ModuleManifest("core.photos", Res.string.photos_widget_label,
        Res.string.photos_widget_description, ModuleCategory.PERSONAL, 75, true, scope = ModuleScope.LOCAL)
    override val route = "photos"
    override val icon = Icons.Filled.PhotoLibrary
    @Composable override fun Screen(modifier: Modifier) = PhotoScreen(LocalWidgetInstance.current, modifier)
}

package io.github.renicrevolution.driveby

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

// Keep the small set of file and navigation symbols in the APK.
private fun outline(name: String, path: String) =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = PathParser().parsePathString(path).toNodes(),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ).build()

object Symbols {
    val phone = outline("Phone", "M7 2H17Q19 2 19 4V20Q19 22 17 22H7Q5 22 5 20V4Q5 2 7 2Z M11 19H13")
    val cloud = outline("Cloud", "M7 19H17A5 5 0 0 0 18 9A7 7 0 0 0 4.5 10A4.7 4.7 0 0 0 7 19Z")
    val offline = outline("Offline", "M12 3V15M7 10L12 15L17 10M3 15V19Q3 21 5 21H19Q21 21 21 19V15")
    val transfer = outline("Transfer", "M7 20V4L3 8M7 4L11 8M17 4V20L21 16M17 20L13 16")
    val theme = outline("Theme", "M20 15A9 9 0 0 1 9 4A9 9 0 1 0 20 15Z")
    val folder = outline("Folder", "M2 6Q2 4 4 4H9L12 7H20Q22 7 22 9V18Q22 20 20 20H4Q2 20 2 18ZM2 10H22")
    val document = outline("Document", "M5 2H14L19 7V22H5ZM14 2V7H19M9 12H15M9 16H13")
    val photo = outline("Photo", "M3 3H21V21H3ZM3 17L9 11L13 15L16 12L21 17M15 7H16")
    val video = outline("Video", "M2 5H22V19H2ZM10 9L15 12L10 15Z")
}

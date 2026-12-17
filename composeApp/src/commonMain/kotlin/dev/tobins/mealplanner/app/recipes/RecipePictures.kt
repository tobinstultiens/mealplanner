package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest

/**
 * How to fetch recipe photos: they come from our own server, behind the login, so a request carries
 * the account's access token. [accessToken] is asked for every request, because the token is renewed
 * while the app runs. Null (the default of [LocalRecipeImages]) means no photos are loaded: the
 * screenshot tests provide a fake loader instead, as they must not reach the network.
 *
 * It uses the same [loader] as the product pictures, and is not governed by their setting: the
 * photos are not the stores'.
 */
class RecipeImages(val loader: ImageLoader, val serverUrl: String, val accessToken: () -> String?)

val LocalRecipeImages = staticCompositionLocalOf<RecipeImages?> { null }

/**
 * The full address of a recipe's photo, or null when the recipe has none. The server gives the
 * address relative to itself; only such addresses are accepted, so the token cannot be sent to
 * another host.
 */
fun recipePictureAddress(serverUrl: String, imageUrl: String?): String? {
    if (imageUrl == null || !imageUrl.startsWith("/") || imageUrl.startsWith("//")) return null
    return serverUrl.trimEnd('/') + imageUrl
}

/**
 * What [RecipePhoto] draws; only exists for a recipe that has a photo and when photos can be loaded. [source] is the photo's
 * address on our own server, or the JPEG of one chosen in the editor and not saved yet ([chosenPicture]).
 */
class RecipePicture internal constructor(internal val source: Any, internal val images: RecipeImages)

/**
 * The photo to show for [imageUrl], or null. Callers build two looks from this: with a photo, the
 * photo; without one, exactly the layout there was before, with no box, placeholder or space kept.
 */
@Composable
fun recipePicture(imageUrl: String?): RecipePicture? {
    val images = LocalRecipeImages.current ?: return null
    return recipePictureAddress(images.serverUrl, imageUrl)?.let { RecipePicture(it, images) }
}

/** [jpeg], a photo taken or chosen in the recipe editor and not saved yet (issue 645), to show where the recipe's goes. */
@Composable
fun chosenPicture(jpeg: ByteArray): RecipePicture? = LocalRecipeImages.current?.let { RecipePicture(jpeg, it) }

/** The tag of every [RecipePhoto], so that a test finds where a photo is shown. */
const val RecipePhotoTag = "recipe-photo"

/**
 * The photo, cropped to fill [modifier]'s size with corners of [corner]. Decorative: the title beside it
 * names the recipe. While it loads, or when it fails, the area shows the theme's surface colour.
 */
@Composable
fun RecipePhoto(picture: RecipePicture, modifier: Modifier = Modifier, corner: Dp = 8.dp) {
    val context = LocalPlatformContext.current
    val token = picture.images.accessToken()
    val request = remember(picture.source, token, context) {
        ImageRequest.Builder(context)
            .data(picture.source)
            // Only an address of our own server goes with the token; a photo on the phone is read from memory.
            .apply { if (picture.source is String) token?.let { httpHeaders(NetworkHeaders.Builder().set("Authorization", "Bearer $it").build()) } }
            .build()
    }
    Box(modifier.testTag(RecipePhotoTag).clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        AsyncImage(
            model = request,
            contentDescription = null,
            imageLoader = picture.images.loader,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

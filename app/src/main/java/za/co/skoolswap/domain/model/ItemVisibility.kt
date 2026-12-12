package za.co.skoolswap.domain.model

/**
 * Buyers only see items that have at least one real https image.
 * Local pending uploads hold content:// or file:// URIs, so they are
 * excluded without needing a syncStatus check. Server-loaded items default
 * to syncStatus "ACTIVE", which the old SYNCED check wrongly rejected.
 */
fun Item.hasUsableBuyerImage(): Boolean {
    val coverIsHttps = coverImage?.startsWith("https://", ignoreCase = true) == true
    if (coverIsHttps) return true

    return images.any { it.url.startsWith("https://", ignoreCase = true) }
}

fun List<Item>.forBuyerCatalog(): List<Item> = filter { it.hasUsableBuyerImage() }
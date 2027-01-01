package app.komanoki.image

import kotlin.math.abs

/** Whether two fingerprints from [ImageStore.fingerprint] show the same picture. */
fun samePicture(a: Long, b: Long): Boolean = abs((a and 255) - (b and 255)) <= 1 && ((a ushr 8) xor (b ushr 8)).countOneBits() <= 4

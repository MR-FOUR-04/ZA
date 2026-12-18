package mihon.domain.extension

/**
 * One extension store whose catalog could not be fetched. Surfaced in the
 * extensions UI with a retry action so a failing store never looks like an
 * empty catalog.
 */
data class StoreFetchFailure(
    val storeName: String,
    val indexUrl: String,
    val message: String?,
)

/** Result of fetching every enabled store's catalog. */
data class StoreFetchReport<T>(
    val extensions: List<T>,
    val failures: List<StoreFetchFailure>,
)

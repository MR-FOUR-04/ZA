# The subsampling-scale-image-view AAR links against the tachiyomi.decoder API by name;
# keep the shim classes intact (same rules the retired image-decoder library shipped).
-keep class tachiyomi.decoder.ImageDecoder { *; }
-keep class tachiyomi.decoder.ImageDecoder$Companion { *; }
-keep class tachiyomi.decoder.ImageType { *; }
-keep class tachiyomi.decoder.Format { *; }
-keep class tachiyomi.decoder.Format$Companion { *; }

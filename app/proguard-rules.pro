# Retrofit reads the generic return types of MealieApi (for example PageDto<RecipeSummaryDto>) at runtime.
-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keep,allowobfuscation,allowshrinking interface app.aroma.data.sync.mealie.MealieApi

# The Anthropic SDK ships its own rules; OpenTelemetry, which it brings along, names an annotation of
# AutoValue that is only read at compile time.
-dontwarn com.google.auto.value.AutoValue

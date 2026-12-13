# Minify is off. If you turn it on for a Play release, keep the serializable models:
-keep,includedescriptorclasses class io.github.jonathandwise.consensus.**$$serializer { *; }
-keepclassmembers class io.github.jonathandwise.consensus.** { *** Companion; }

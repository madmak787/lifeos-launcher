# LIFE.OS release shrinking.
#
# Only unused code from the bundled Kotlin standard library is removed. Nothing is renamed and every class of
# LIFE.OS itself is kept whole, so the shipped bytecode stays as readable for anyone auditing it as before, and
# crash reports keep real class, method and line names.

-dontobfuscate
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*

# All of LIFE.OS, untouched.
-keep class me.khanamir.lifeos.** { *; }

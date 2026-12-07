# Our own classes keep their names and members: libriba.so registers natives on
# app.riba.hook.NativeBridge, LSPlant calls HookedMember.callback by reflection,
# and the patcher points TikTok at app.riba.Riba.attach. Readable stack traces
# in the diary are a bonus.
-keep class app.riba.** { *; }

# Everything else in our dex is library code (the Kotlin stdlib). TikTok ships
# its own, shrunk and renamed, under the very same class names, and the class
# loader would hand us TikTok's copy. Moving ours under a package nobody else
# uses makes the two impossible to mix up.
-repackageclasses 'app.ribalib'
-allowaccessmodification
-dontwarn **

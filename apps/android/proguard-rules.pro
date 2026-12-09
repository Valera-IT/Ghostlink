# Модели Firestore читаются вручную из DocumentSnapshot, рефлексия не используется.

# Ghostlink uses the public key from the generated pair. Only the optional
# JDK provider bridge for deriving a public key from a private key needs these.
-dontwarn org.bouncycastle.jce.ECNamedCurveTable
-dontwarn org.bouncycastle.jce.spec.ECNamedCurveParameterSpec
-dontwarn org.bouncycastle.math.ec.ECFieldElement
-dontwarn org.bouncycastle.math.ec.ECPoint

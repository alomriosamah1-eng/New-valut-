# ARCHITECTURE — خزنتي

## 1. نظرة عامة

تطبيق أحادي النشاط (single-activity)، يعمل **دون اتصال بالكامل**، مبني بـ Kotlin + Jetpack Compose وفق Clean Architecture وMVVM مع لمسات MVI (حالات UI غير قابلة للتغيير عبر `StateFlow`).

```
┌────────────────────────────────────────────────┐
│ UI (Compose)  feature/* screens                │  ← تستهلك StateFlow فقط
├────────────────────────────────────────────────┤
│ Presentation  ViewModels (MVI intents → state) │  ← Hilt @HiltViewModel
├────────────────────────────────────────────────┤
│ Domain-ish    Repositories (interfaces+impls)  │  ← المصدر الوحيد للحقيقة
├────────────────────────────────────────────────┤
│ Data          Room · DataStore · EncryptedFile │
│               Store · VaultKeyManager          │
├────────────────────────────────────────────────┤
│ core:security وحدة JVM نقية (لا Android)       │  ← قابلة للاختبار بالكامل
└────────────────────────────────────────────────┘
```

### الوحدات

| الوحدة | الدور |
|---|---|
| `core:security` | JVM نقي: ترميز KHZT v1، PBKDF2، PinPolicy، Throttle، RecoveryNormalizer، Checksums، SecureBytes. صفر تبعيات أندرويد → 37 اختبار وحدة سريع. |
| `core:designsystem` | رموز الألوان/التدرجات، الثيم (فاتح/داكن)، مكونات زجاجية (GlassCard، AccentGradientButton، ItemRow…). |
| `app` | كل ما يتصل بأندرويد: Room، Keystore، DataStore، الشاشات، DI. |

## 2. قرارات معمارية (قرار / بدائل / مقايضة)

### 2.1 وحدة أمان JVM نقية
- **القرار**: كل منطق التشفير القابل للعزل في `core:security` بلا Android.
- **بدائل**: وضعه في `app` أو استخدام مكتبة تشفير جاهزة (Tink).
- **المقايضة**: كتبنا ترميز KHZT بأنفسنا (أبسط، مدقَّق بالاختبارات، بلا اعتماد إضافي) مقابل عدم الاستفادة من تدقيق Tink المجتمعي. اختبرنا الترميز ضد العبث وإعادة الترتيب صراحةً.

### 2.2 مفتاح لكل خزينة، ملفوف 3 مرات
- **القرار**: `VaultKeyManager` هو **الحامل الوحيد** لمفتاح الخزانة في الذاكرة؛ المفتاح (256-bit) يُغلَّف بـ: KEK مشتق من PIN + KEK مشتق من سر الاستعادة + مفتاح Keystore مرتبط بالبصمة (`setUserAuthenticationParameters` على API 30+، و`setUserAuthenticationRequired` على 26–29).
- **بدائل**: مفتاح واحد عام لكل الخزائن (أبسط لكن يخرق العزل)؛ أو فك التشفير لكل عملية (بطيء).
- **المقايضة**: تعقيد إدارة مفاتيح أعلى مقابل عزل صارم: اختراق مسار PIN لا يكشف خزائن أخرى، وتغيير PIN/البصمة لا يمس البيانات.

### 2.3 صيغة ملفات KHZT v1
- **القرار**: `magic + version + 8B nonce-prefix`، ثم أجزاء 1MiB بـ AES-256-GCM حيث `AAD = magic||ver||prefix||chunkIndex` — يمنع إعادة ترتيب الأجزاء أو استبدالها بين الملفات؛ SHA-256 تدفقي للنزاهة.
- **بدائل**: EncryptedFile (Jetpack Security) — مهجور وغير تدفقي؛ أو تشفير الملف كاملًا في الذاكرة — يستحيل مع فيديوهات كبيرة.
- **المقايضة**: ترميز مخصص يجب صيانته مقابل تحكم كامل بالبحث (seek) والذاكرة الثابتة.

### 2.4 بث الفيديو عبر VaultDataSource
- **القرار**: `RandomAccessFile` + فك تشفير الجزء المطلوب عند `read/seek` — يشغّل ExoPlayer ملفات مشفّرة دون فك كامل.
- **بدائل**: فك مؤقت لملف كامل (يستهلك تخزينًا ويسرّب بيانات صريحة على القرص).
- **المقايضة**: كود DataSource مخصص (media3 API غير مستقر → `@OptIn(UnstableApi)`) مقابل عدم وجود أي بيانات صريحة على القرص أبدًا.

### 2.5 Room + عزل بـ vaultId
- **القرار**: قاعدة واحدة، كل جدول يحمل `vaultId` بـ FK و`ON DELETE CASCADE`؛ الاستعلامات مفلترة إلزاميًا بالاختبار (`VaultFlowTest` يتحقق من العزل ومن أن الملاحظات مخزّنة كنص مشفّر).
- **بدائل**: قاعدة بيانات لكل خزينة (عزل فيزيائي أقوى لكن تعقيد ترحيل وإدارة ملفات).
- **المقايضة**: العزل هنا منطقي-مشفّر (المحتوى مشفّر أساسًا) مقابل إدارة أبسط وأداء أفضل.

### 2.6 Hilt + Repository interfaces
- **القرار**: Hilt 2.60.1 (يتطلب AGP 9)، واجهات مستودعات مع implementations، `@Singleton` لـ VaultKeyManager وMediaQueryState.
- **المقايضة**: وقت بناء أطول (KSP+KAPT-free) مقابل قابلية اختبار كاملة (استبدلنا BiometricKeyProvider بـ fake في الاختبارات).

### 2.7 واجهة زجاجية بلا Blur
- **القرار**: Glassmorphism بتدرجات لونية + ارتفاعات خفيفة بدل `RenderEffect` blur.
- **المقايضة**: مظهر أقل «زجاجية نقية» مقابل أداء/بطارية أفضل — مطلب صريح من المتطلبات.

### 2.8 أيقونات متجهة خاصة بدل material-icons-extended
- **القرار**: 31 أيقونة vector في `res/drawable` عبر `painterResource`.
- **السبب**: BOM 2026.08 قلّص مجموعة الأيقونات الأساسية، و`material-icons-extended` مهجور وضخم.
- **المقايضة**: ملفات أكثر مقابل حجم APK أصغر واستقرار عبر التحديثات.

### 2.9 الأموال كنص (TEXT)
- **القرار**: المبالغ `TEXT` بدقة عشرية محفوظة.
- **السبب**: Float/Double يفقدان الدقة العشرية؛ BigDecimal في Room يتطلب محولات بلا مكسب حقيقي هنا.

## 3. تدفق البيانات الرئيسي

**فتح الخزانة**: UnlockScreen → UnlockViewModel → VaultRepository.unlock → PinPolicy/Throttle → اشتقاق KEK → فك غلاف المفتاح → VaultKeyManager يحمل المفتاح → الغرف تُفتح.

**استيراد وسيط**: PickVisualMedia → MediaRepository.import → EncryptedFileStore.encryptNew (تدفقي + SHA-256) → صف Room → حذف الأصل بموافقة `createDeleteRequest`.

**قفل**: watchdog / زر القفل → VaultKeyManager يمسح المفاتيح (SecureBytes.wipe) → مسح كاش FileProvider → شاشة القفل.

## 4. مكدس الإصدارات (مثبَّت ومُختبَر)

Gradle 9.7.1 · AGP 9.3.2 · Kotlin 2.4.10 (مدمج) · KSP 2.3.11 · Hilt 2.60.1 · Compose BOM 2026.08.00 · Room 2.8.4 · DataStore 1.2.1 · navigation-compose 2.10.0 · lifecycle 2.11.0 · media3 1.11.0 · Coil3 3.6.0 · biometric 1.1.0 (مستقر؛ `biometric-ktx` ألفا فقط) · coroutines 1.11.0 · اختبارات: JUnit4 + Robolectric 4.16.1 + mockk 1.14.11 + turbine 1.2.1.

**minSdk 26 · compileSdk 37 · targetSdk 36 · JDK 21.**

> ملاحظة AGP 9: إضافة `org.jetbrains.kotlin.android` مرفوضة (Kotlin مدمج)؛ `buildConfig` معطّل افتراضيًا → فُعّل يدويًا؛ `biometric-ktx` لا يملك إصدارًا مستقرًا → استخدمنا `biometric` العادي.

## 5. الأداء

- لا تحميل كامل للمكتبة: Paging-less لكن كل الاستعلامات مفلترة/مفهرسة، والصور تُبث عبر Coil بلا كاش قرصي (أمانًا)، والفيديو تدفقي.
- ذاكرة ثابتة أثناء البث (فك جزء 1MiB في المرة).
- إقلاع: نشاط واحد + قفل فوري؛ Baseline Profiles على خارطة الطريق.

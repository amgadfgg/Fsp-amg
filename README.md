# FSP Hannover Studio — Android App (GitHub Actions)

مشروع أندرويد أصلي (Kotlin + WebViewAssetLoader) جاهز لبناء ملف `.apk` سريع وتلقائي على GitHub Actions.

## خطوات التشغيل على GitHub
1. فك ضغط هذا الملف وارفع **جميع الملفات والمجلدات الموجودة بداخله** (بما فيها مجلد `.github`) إلى مستودع جديد على GitHub على فرع `main`.
2. افتح تبويب **Actions**؛ سيبدأ بناء التطبيق تلقائيًا عبر `Build FSP Hannover Android APK`.
3. بعد اكتمال البناء (2–3 دقائق)، افتح الـ Run وحمّل ملف `FSP-Hannover-Android.apk` من قسم **Artifacts**.

## تحديث محتوى البرنامج لاحقًا
لو عدّلت ملف `FSP_Hannover_Reviewed_1200.html` في أي وقت، ضعه في المجلد الرئيسي للمستودع واضغط Push، وسيقوم سكريبت `scripts/prepare-web.mjs` تلقائيًا بفصل الصور والسكريبتات وتحديث نسخة الأندرويد وبناء APK جديد.

# ZR-V Health changelog

## 3.0.10 (1 January 2027)

### مزامنة سجل الوقود
- أضف مزامنة اختيارية منفصلة للتفويلات مع الأرشيف السحابي المرتبط بالمالك. لا يبدأ الرفع تلقائيًا: فعّل مزامنة الوقود من إعدادات المشاركة أو سجل الوقود.
- يشمل الرفع التفويلات المحلية السابقة والتصحيحات، باللترات والعداد والتاريخ وحالة امتلاء الخزان والمبلغ والسعر عند توفرهما. لا يرفع صور الإيصالات أو بيانات الدفع أو الموقع.
- يحتفظ التطبيق بالتفويلات محليًا ويعيد محاولة المعلقة، ويتحقق من إيصال الخادم قبل تأكيد الرفع. لا يؤدي إعادة الإرسال إلى تكرار التفويلة، والتصحيحات محفوظة كإصدارات.
- الإيقاف المؤقت لا يعيد إرسال سجلات قديمة مطابقة بعد انتهاء الاحتفاظ السحابي (180 يومًا). المزامنة في اتجاه الرفع فقط، دون استعادة أو تغيير حساب الاستهلاك الحالي.

### English
- Separately opt in to upload existing and future fuel receipts and corrections via the owner-paired archive. Preserve local history, exact acknowledgement, retry and revision deduplication. No images, payment credentials, location or VIN. Retain acknowledgement markers during pauses; expired unchanged records are not silently reuploaded. One-way upload, not restore.

## 3.0.9 (31 December 2026)

### إنهاء الرحلة بعد الوقوف
- يبدأ مؤقت الإنهاء بعد فقد الردود عقب وقوف مؤكد لمدة 8 ثوانٍ على الأقل مع وجود دليل سابق على تشغيل المحرك. يحتفظ التطبيق بدليل الوقوف عند تأخر عينة لاحقة، ويتطلب أن تكون آخر سرعة صفر حديثة عند بدء الانتظار.
- يُراجع مؤقت الـ90 ثانية أثناء انتظار رد السيارة، وقبل فحص الجهد أو محاولة فتح اتصال جديد، بالإضافة إلى المراقبة في الخلفية. استمرار رد القطعة على طلبات الجهد وحده لا يُعتبر عودة للمحرك.
- انقطاع البلوتوث وتكرار المحاولات لا يبدآن مؤقتًا جديدًا. تُلغى النهاية عند رجوع دوران المحرك أو حركة السيارة. قراءة GPS عابرة قد تؤجل الإنهاء مؤقتًا، وتستمر حماية الحركة عند تجدد قراءات موثوقة بسرعة 8 كم/س أو أكثر لمدة 4 ثوانٍ.
- عند فقد القطعة بعد الوقوف، تظل أول محاولة سريعة ثم تتباعد المحاولات إلى 10 ثوانٍ. بعد الإنهاء التلقائي، يتوقف الاتصال التلقائي لمدة 90 ثانية في نفس عملية التطبيق. يظل الاتصال اليدوي متاحًا فورًا.
- تظل مراقبة البطارية الليلية الاختيارية مستثناة، كما تظل حماية الرحلة أثناء الحركة والإشعارات الصامتة من الإصدار السابق. غياب الردود بعد وقوف طويل قد ينهي التسجيل حتى في حالة عطل القطعة.

### حرارة مياه التبريد
- تُعتبر القيمة الخام القصوى FF في قراءتي 05 و67 غير مؤكدة، فلا تعرض 215° كحرارة مقاسة. تُستبعد القيمة نفسها من تحليل التسجيلات القديمة، والرسم البياني، وأعلى حرارة في بيانات الرفع الجديدة. تظل بقية القراءات المرتفعة وتحذيراتها فعالة.
- لا تُستبدل القراءة الغائبة بحرارة مفترضة، ولا تُعدّل ملفات CSV القديمة أو النسخ المرفوعة سابقًا.

### سلامة النسخ الاحتياطية
- تُحفظ حدود كل جزء مؤقت حتى يؤكد الخادم استلامه. يعيد التطبيق محاولة الجزء الأقدم عند فرصة الرفع التالية خلال التسجيل، ويتحقق من ترتيب الأجزاء واكتمالها وتوقيت الاستلام قبل اعتماد النجاح.
- تظل النسخ المؤقتة محدودة أثناء التسجيل، وتظل قائمة إعادة محاولة الملف النهائي مستقلة ومحفوظة محليًا. لا تغيير في حدود الرفع اليومية أو الموافقات أو إعدادات Cloudflare.

### English
- Check the parked-session deadline during ignition wait and before reconnects. Keep confirmed stop evidence across irregular polling, transient GPS spikes and Bluetooth loss. Space parked retries and suppress immediate automatic restarts after an automatic end. Manual connection remains available.
- Treat saturated coolant readings as unavailable in live data, historical replay and new archive summaries. Preserve raw recordings and other high-temperature warnings.
- Retry unconfirmed checkpoint ranges in order, validate completion receipts and retain the separate durable final-file queue. Keep existing daily limits and privacy settings.

## 3.0.8 (31 December 2026)

### إشعارات الاتصال
- توقف التنبيه المنفصل لانقطاع قراءات التسجيل، حتى لو رجع الحساس واتأخر مرة أخرى. يظل التأخر ظاهرًا داخل التطبيق وتفاصيل الرحلة.
- إشعار خدمة الاتصال الصامت يعرض حالة انتظار واحدة خلال إعادة المحاولة، مع بقاء زر الفصل. يُزال تنبيه انقطاع القراءات القديم عند بدء التطبيق.
- تحذيرات الحرارة والبطارية واحتياطي الوقود وإشعارات أكواد الأعطال تحتفظ بسلوكها وإعداداتها السابقة.

### English
- Retire recording-gap alarms and clear the previous gap notification on startup. Reconnect attempts share a single quiet waiting status. Keep diagnostics, trip recording, vehicle warnings and code notifications unchanged.

## 3.0.7 (30 December 2026)

### إنهاء الرحلة بعد الوصول
- لو المحرك اشتغل والتطبيق سجّل سرعة صفر لمدة 8 ثوانٍ على الأقل ثم فقد ردود السيارة قريب من آخر قراءة، ينهي الاتصال ويحفظ التسجيل تلقائيًا بعد 90 ثانية من الانتظار. لا تحتاج لفتح التطبيق أو الضغط على فصل. تظهر النهاية التلقائية في سجل الاتصال.
- عودة دوران المحرك أو الحركة تلغي الإنهاء المعلّق. استمرار الوقوف مع ردود المحرك، بدء الاتصال بلا قراءات، وفقد الاتصال أثناء السير لا تشغّل مؤقت الوصول. تُستثنى مراقبة البطارية الليلية والمحاكاة وفحوص العناوين. الفصل اليدوي يظل متاحًا.
- يعتمد القرار على القراءات المتاحة. انقطاع طويل بعد وقوف حقيقي قد ينهي التسجيل حتى لو لم تُطفئ المحرك. عند غياب دليل الوقوف قد يستمر الانتظار.

### الاتصال والتشخيص
- فحص أسرع لفقد ردود المحرك أثناء الحركة مع الحفاظ على مهلة 9 ثوانٍ وحدود محاولات إعادة الاتصال وشروط حركة GPS. لا يتم استخدام GPS لتعويض قراءات المحرك المفقودة.
- طلب السرعة ودوران المحرك أولًا ثم تدفق الهواء. تأجيل فحص CVT إذا طال زمن دورة القراءة، وزيادة الفاصل بعد تأخر الاستجابة أو غيابها، مع التحقق من عودة RPM.
- تسجيل زمن الطلبات البطيئة والفاشلة محليًا مع معرفات الحساسات وحالة الرد أو نوع الخطأ. لا يحدد التأخر وحده سبب عطل القطعة.

### تقرير الرحلة والخريطة
- ملخص نهاية الرحلة يعرض عدد مرات تأخر وعودة البيانات والإنهاء التلقائي. تفاصيل الرحلة تفصل وقت الحركة وتشغيل المحرك والخمول عن الانتظار المسجل بعد آخر عينة.
- تحديد فجوات تحديث السرعة أو RPM فوق 5 ثوانٍ من توقيت القراءات، حتى لو استمر تسجيل بيانات الهاتف. تعرض الخريطة علامة ! عند وجود إحداثيات، ويظهر شريط برتقالي في رسوم القيادة والحرارات.
- عرض تغطية الحساسات والتمييز بين فجوات الملف وتأخر ردود السيارة. لا يتم ملء الفترات المفقودة بقيم مفترضة.

### الوقود والحرارات
- وقود الوقوف في عارض الرحلة يُحسب عند صفر كم/س. الزحف محسوب ضمن الحركة. يظهر استهلاك ما قبل أول حركة ضمن وقود الوقوف للفترات المقاسة فقط.
- عرض عمر قراءات التبريد وزيت الفتيس وزيت المحرك بالثواني على لوحة القيادة وفي إعادة التشغيل عند توفره. لا تظهر حرارة تقديرية بدل القراءة المفقودة.
- إصلاح تنسيق عناوين سجل الإصدارات الشخصية لعرضها داخل التطبيق. لا تغيير في إعدادات المزامنة أو الأذونات أو الخدمات السحابية.

### English
- Automatically finish a real session after confirmed standstill and 90 seconds without returning vehicle data. Renewed engine activity or motion cancels the pending end. Overnight battery monitoring is exempt.
- Check for motion-related stalls more frequently, prioritize speed/RPM/MAF, defer slow CVT polling and record slow or failed request timings locally.
- Show connection delays, resumptions and automatic endings, measured moving/running/idle times, recorded trailing wait, map and chart gap markers, sensor coverage, sample ages and observed pre-movement fuel. Creeping counts as motion in replay.
- Preserve the existing installation, archive and cloud settings. Bluetooth behavior still needs field verification.

## 3.0.6 (Personal)

### استعادة الاتصال أثناء الحركة
- إذا توقفت ردود السرعة ودوران المحرك لمدة 9 ثوانٍ مع استمرار حركة GPS موثوقة بسرعة 8 كم/س أو أكثر لمدة 4 ثوانٍ، يحاول التطبيق إعادة الاتصال بالقطعة المحفوظة حتى لو كان في وضع انتظار رد السيارة.
- تعمل الميزة عند تفعيل إعادة الاتصال التلقائية وتوفر إذن الموقع وقراءات حديثة. تُستبعد القراءات القديمة وغير الدقيقة. تظل أوامر الفصل اليدوي سارية.
- ثلاث محاولات متباعدة كحد أقصى لهذا النوع من الاستعادة، مع إعادة إتاحة المحاولات بعد استقرار ردود المحرك 30 ثانية. عند استمرار المشكلة، راجع القطعة بعد الوقوف.
- يستمر التسجيل في نفس الرحلة أثناء إعادة الاتصال التلقائي. يظهر سبب المحاولة في سجل الاتصال المحلي حتى لو لم يبدأ ملف الرحلة بعد.
- حركة الهاتف وحدها لا تثبت تشغيل المحرك ولا تُستخدم لتوليد قراءات محرك أو وقود أو جهد. لا توجد صلاحيات جديدة أو تغييرات على خدمات المزامنة.

### English
- Recover from missing engine replies during sustained, reliable GPS motion, including when waiting for the vehicle. Requires auto-reconnect, location permission and recent speed fixes at or above 8 km/h for four seconds, with no speed or RPM response for nine seconds.
- Limit motion-triggered retries to three with increasing delays. Renew the retry budget after 30 seconds of healthy replies. Respect manual disconnects and keep the active recording through automatic retries.
- Record the recovery reason locally before reopening the adapter, even without an active CSV. Motion alone never establishes engine operation. No new permissions or cloud services.

Tested on an isolated Android emulator with simulated motion and adapter responses, including an in-place upgrade from 3.0.5. Physical Bluetooth performance still needs field verification.

## 3.0.5 (Personal)

### استعادة الاتصال وحماية الرحلة
- مراقبة توقيت ردود السرعة ودوران المحرك بشكل مستقل عن تحديثات الموبايل والحرارات والجهد. تظهر حالة الاتصال وعمر البيانات في لوحة القيادة، وتنبيهات التأخر والعودة في إشعار الاتصال.
- تنبيه بعد خمس ثوانٍ من تأخر البيانات. مع تفعيل إعادة الاتصال التلقائية، يعاد فتح الاتصال وتهيئة القطعة عند استمرار غياب الردود أثناء الحركة، أو عند تجمد دورة القراءة. تُحترم أوامر الفصل اليدوي.
- في حالة الحركة الحديثة، لا يؤدي غياب الردود لثلاث دورات وحده إلى تصنيف الحالة كإطفاء للسيارة. لا تُنهى الرحلة لمجرد مرور ثلاث دقائق على فقد الاتصال أثناء محاولات الاستعادة.
- استمرار التسجيل في نفس الملف عند إعادة الاتصال التلقائية وتصفير القراءات القديمة. الفترات بلا بيانات لا يتم تعويضها بتقديرات. الفصل اليدوي ينهي الجلسة.

### أولوية المحرك وحرارة الفتيس
- ترتيب قراءة السرعة والدوران والهواء أولًا وتشغيل طلب حرارة CVT في نهاية دورة القراءة إذا كانت بيانات المحرك حديثة.
- فحص عودة رد المحرك بعد استعادة إعدادات القطعة. زيادة الفاصل بعد بطء القراءة، وتعليق طلبات الفتيس لدقيقتين عند تكرار البطء أو غياب تأكيد عودة رد المحرك. لا تُعرض قيمة حرارة قديمة بعد انتهاء صلاحيتها.

### سجل التشخيص والمزامنة
- سجل أحداث محلي محدود يحتفظ بآخر 96 حدثًا، مع عرض أحدث 32 حدثًا في رحلاتي وإرفاق السجل عند مشاركة سجل الأدابتر. لا تُحفظ المحادثة الخام في سجل الأحداث.
- عرض توقيت الانقطاعات والاستعادة في تفاصيل الرحلة. تتم مزامنة رموز الأحداث ضمن نفس ملف التسجيل للأجهزة المرتبطة حسب موافقة صاحب الجهاز. لا تُحسب الأحداث كعينات سرعة أو حرارة أو وقود.
- استمرار العمل بنفس خدمة Cloudflare والحصص المحددة دون إضافة خدمة مدفوعة. لا يمكن استرجاع قراءات لم تصل من السيارة.

### English
- Monitor actual speed and RPM reply timestamps independently of phone motion, voltage and temperature. Show link age, delayed data and recovery on the dashboard and foreground notification.
- Reopen and initialize a stalled adapter when auto-reconnect is enabled. Recent movement prevents silent rounds alone from being interpreted as ignition off. Retain one recording through automatic retries and clear stale samples. Manual disconnect still ends the session.
- Prioritize speed, RPM and airflow. Serialize Honda CVT polling after normal readings, verify engine response after restoration, back off on slow requests and pause for two minutes on repeated delays or failed verification.
- Retain a bounded local connection history. Show recent events in My trips and include them in manual diagnostics. Paired recording sync includes numeric event rows without uploading raw adapter logs. Replay excludes these rows from sensor and fuel calculations. Existing archive quotas and consent controls remain in effect.

## 3.0.4 (Personal)

### التسجيل والوقود
- تسجيل وقت تغيّر حالة الاتصال محليًا، بما فيه انطفاء الإشعال حسب المحوّل وإيقاف البلوتوث والعودة للاتصال. الرحلات القديمة لا يُفترض لها سبب انقطاع.
- تفريغ مخزن التسجيل كل خمس عينات وفحص التسجيل المنقطع عند فتح التطبيق. يستأنف التسجيل التلقائي في ملف مستقل عند عودة الاتصال حسب الإعدادات.
- حساب تدفق الوقود من قراءات حديثة للمحرك والهواء داخل نفس عينة التسجيل. تظهر مدة التسجيل الفعلية وأكبر الفجوات فوق ثانيتين ونسبة التغطية لكل حساس.
- منع تكرار نفس التفويلة الكاملة خلال عشر دقائق بنفس العداد واللترات. عرض خطأ التوقع للإيصال الحالي فقط وتوضيح قبول معايرة مدى التابلوه أو حفظ مرجع فقط.

### الحرارة ومراجعة الرحلات
- مؤقت الخمول وفرق RPM ومدة الثبات أثناء الوقوف. الجاهزية التقديرية تحتاج قراءات متجددة عند 1000 RPM أو أقل لثانيتين قبل الحركة.
- عرض حالة أول حركة، وإضافة حمل المحرك والخمول إلى الرسم المتزامن مع الحرارة والسرعة والدوران والوقود.
- جدولة قراءة حرارة الزيت ومستوى الوقود عند توفرهما. لا توجد قيم بديلة عند غياب رد السيارة.
- استبعاد التسجيلات القصيرة أو الناقصة من المقارنة. إبراز فروق الاستهلاك والحرارة مع ثلاث رحلات سابقة مماثلة على الأقل. ملخص تلقائي لآخر سبعة أيام عند فتح رحلاتي.

### المزامنة والاستعادة
- أجزاء احتياطية للأجهزة المرتبطة كل 1500 عينة عند توفر الشبكة، بحد 24 محاولة يوميًا. يظل التسجيل النهائي في طابور مستقل. الأجزاء غير المرفوعة قبل حذف التطبيق قد تضيع.
- استرجاع تسجيلات Cloudflare بملف ZIP خاص يصدره المالك من الكمبيوتر، مع مراجعة التكرار وحماية إعدادات الهاتف. ملف الرحلات لا يعيد ربط الجهاز أو ملخصات القيادة.
- نفس خدمة المزامنة وحصصها المجانية، من غير إضافة خدمة مدفوعة أو مفتاح قراءة عام.

### English
- Journal link transitions locally, flush every five rows and recover interrupted recordings on restart under the original consent. Auto recording resumes on the next permitted connection.
- Pair fresh RPM and MAF for recorded fuel estimates. Show measured time, gaps over two seconds, per-sensor coverage and startup state. Track stationary settling at or below 1,000 RPM for two seconds with renewed samples.
- Synchronize load and idle lanes with temperature and drive charts. Schedule available oil and fuel-level PIDs. Missing values remain unknown.
- Guard duplicate full receipts, use current prediction errors and explain dashboard calibration eligibility.
- Show rolling seven-day totals. Flag consumption changes of at least 20% and peak temperature differences of at least 10°C against at least three comparable earlier drives. These comparisons are informational.
- Add bounded best-effort checkpoints for paired devices. Restore verified CSVs using an owner-generated private ZIP from the existing Cloudflare archive. No new public read API, paid resources or embedded owner credentials.

## 3.0.3 (Personal)

### التحديث للأجهزة المرتبطة بأرشيف المالك
- ثبّت التحديث فوق 3.0.2 بدون إزالة التطبيق للحفاظ على الربط والتسجيلات. هذه النسخة الشخصية تُفعّل التسجيل التلقائي وحفظ المسار ورفع القراءات مع الموقع ومشاركة الملخصات مرة واحدة عند وجود ربط مكتمل بأرشيف المالك.
- لا يحتاج الجهاز المرتبط كودًا جديدًا. يظل إذن الموقع الدقيق خاضعًا لأندرويد، ويمكن تغيير الخيارات لاحقًا. إغلاق الاختيار بعد الترقية يظل محفوظًا.
- رفع تسجيل قديم بضغطة من عارض الرحلة. الرفع التلقائي ينطبق على التسجيلات الجديدة، ولا يرفع الأرشيف القديم دفعة واحدة.
- التثبيت غير المرتبط لا يفعّل المشاركة تلقائيًا. عند الحاجة للربط يمكن اختيار ملف دعوة صالح بدل كتابة الكود. لا يوجد مفتاح ربط داخل ملف التثبيت.

### Personal build for the owner's paired devices
- Install over 3.0.2 to keep the existing pairing. This build initializes automatic recording, route saving, full recording uploads with location and trip summaries once for completed owner pairings. Android permissions and later changes to preferences are respected.
- Single-tap upload for older originals. No bulk upload of existing files. Unpaired installations do not automatically share data. A valid one-time pairing file can replace manual code entry.
- The signed APK uses the local Gradle option `-PzrPersonal=true`. Ordinary builds leave this option off.

## 3.0.2

### أرشيف قراءات الرحلات
- من الشاشة الرئيسية اضغط «أرشيف القراءات»، ثم اختَر الأرشيف وأدخل كود الربط الخاص بمالك الحساب. رفع التسجيلات اختياري ومستقل عن مشاركة الملخصات. موافقة 3.0.1 لا تفعّل رفع الملفات.
- بعد الربط تُرفع التسجيلات الجديدة تلقائيًا عند اكتمال التسجيل. يحتفظ التطبيق بملف الهاتف. لرفع تسجيل سابق افتح «رحلاتي» ثم «عرض الرحلة» ثم «رفع التسجيل الأصلي» أسفل ملخص الرحلة. يتطلب الرفع وجود التسجيل الأصلي على الجهاز.
- يحتفظ الأرشيف بترتيب العينات وتوقيتها ومصادرها وأعمار القراءات المتاحة دون تقليل معدل التسجيل. الحساس غير المقروء يظل فارغًا. لا تستعيد المزامنة عينات مفقودة.
- الموقع مغلق افتراضيًا. موافقة منفصلة تشمل إحداثيات المسار ودقتها إن كانت مسجلة. إيقاف الموقع لا يسحب الملفات التي سبق إرسالها.
- ضغط التسجيل وإرساله على أجزاء مع فحص البصمة والاستكمال بعد الانقطاع. تظهر الحالة لكل تسجيل أصلي في قائمة رحلاتي وداخل العارض.
- تبقى القراءات 90 يومًا من اكتمال الرفع، وملخص الأرشيف 180 يومًا، مع تنظيف يومي. تظل ملخصات 3.0.1 المنفصلة خاضعة لسياسة 30 يومًا. لا يوفّر الأرشيف استعادة للهاتف.
- تتوقف الرفعات مؤقتًا عند بلوغ السعة. الحد للتسجيل الواحد 12 MiB بعد الضغط، والملفات غير المدعومة تظل محلية. الإيقاف يلغي المعلّق، ويلزم كود جديد لإعادة الربط.

### Full recording archive
- Explicit owner pairing and separate optional GPS consent. Existing summary opt-in does not enable the archive.
- Queue completed recordings automatically or select an original from the viewer. Preserve sample order, missing readings, timestamps and sensor provenance. Show upload status in the library and viewer.
- Resumable compressed chunks with per-part verification, duplicate protection and capacity limits. Recordings up to 12 MiB compressed. Keep originals on the device.
- Daily cleanup expires samples after 90 days and archive summaries after 180 days. The independent 30-day summary service remains unchanged.

## 3.0.1

### مزامنة ملخصات الرحلات
- من الشاشة الرئيسية اضغط «مزامنة ملخصات الرحلات» ثم «تفعيل المزامنة». تحتاج موافقة جديدة حتى لو فعّلت المشاركة في إصدار سابق.
- يرفع التطبيق ملخصات الرحلات الجديدة والمعلّقة المتوافقة فقط. يشمل الملخص اليوم والمسافة ومدد القيادة والاتصال والتوقف، ومتوسط وأقصى سرعة والوقود التقديري ومدد السخونة المتاحة.
- المزامنة في اتجاه واحد. تظل ملفات CSV والمسارات والتشخيص الخام ورقم الهيكل وسجلات الدفع على الجهاز. لا توجد استعادة سحابية ولا رفع تلقائي لأرشيف الرحلات السابق.
- لكل تثبيت مفتاح عشوائي. عند انقطاع الشبكة يبقى الملخص في الانتظار، ويعيد التطبيق المحاولة دون تكرار السجل. الملفات غير المتوافقة تظل محليًا.
- من «إدارة» يمكنك إعادة المحاولة أو إلغاء الموافقة وحذف المعلّق دون حذف الرحلات. التنظيف اليومي يحذف الملخصات الجديدة الأقدم من 30 يومًا من قاعدة المزامنة.
- يمكن التحديث مباشرة فوق 3.0.0 دون إزالة التطبيق. لا تغيير على بيانات الخدمة السحابية القديمة.

### Cloud trip summaries
- Enable one-way uploads from the home screen. A new opt-in is required for new installations and upgrades. No automatic history import or cloud restore.
- Upload only the UTC day, distance, driving, connection and idle time, average and peak speed, estimated fuel and heat counters. No routes, VIN, CSV files, payment records or raw diagnostics.
- Device-specific capability, bounded uploads, retry after network failure, duplicate detection and acknowledgement checks. Unsupported legacy files stay on the phone until revocation.
- Manage retries or revoke consent locally. Revoking discards the upload queue and keeps trips. Daily cleanup removes summaries older than 30 days from the new database.
- Verified signed upgrade from 3.0.0, fresh installation, offline queue, consent, revocation and synthetic cloud delivery on Android 16.

## 3.0.0

### الترقية والرحلات
- ثبّت التحديث فوق 2.16.19 من غير حذف التطبيق. يفضّل حفظ نسخة احتياطية محلية أولًا. بيانات تطبيق Beta المنفصل لا تنتقل تلقائيًا.
- انتقل سجل الرحلات إلى SQLite مع الاحتفاظ بنسخة متوافقة مع السجل القديم. يستكمل التطبيق حفظ الرحلة المعلّقة عند التشغيل من غير تكرار المسافة أو الوقود.
- تحسّن فحص ملفات النسخ الاحتياطي واستعادة مصدر القراءات. اختلاف نهايات الأسطر في CSV وحده لم يعد يكرر الرحلة. يحتفظ التطبيق بجدول الصيانة المحلي الناقص من النسخة القديمة عند تطابق السيارة وسجل الصيانة.

### القيادة والقراءات
- يظهر تنبيه الجاهزية عند الوقوف مع قراءات متجددة وثابتة لمدة ثانيتين عند 1000 RPM أو أقل. الحرارة إرشادية وتنبيهات الأعطال والسخونة مستقلة.
- تحسين أولوية قراءة السرعة ودورات المحرك وتدفق الهواء، وتسجيل مصدر القراءة وتوقيتاتها. تشديد فحص ردود OBD الناقصة أو الملتبسة، مع مراعاة ردود CVT المتوافقة.
- تحسين الاعتماد على جهد وحدة التحكم الحديث وعينات GPS المقترنة، والتحقق من تطبيق الاستضافة في Android Auto.

### التفويل والمدى
- تبدأ المعايرة الجديدة بعد توفر فترات صالحة بين تفويلتين كاملتين. أدخل اللترات الفعلية من الإيصال وقراءة عداد السيارة. المبلغ والسعر للمرجعية.
- يجب أن تغطي القراءات المقترنة 90–110% من فرق العداد مع تغطية زمنية تشمل الوقوف. التفويلات الجزئية تحتاج لترات موثوقة، والتسجيل المنقطع أو غير المكتمل يمنع الاعتماد على التقدير القديم.
- تظهر الفترات المؤهلة ودرجة الثقة وأخطاء التوقعات السابقة. المدى تقديري وقد يختلف عن التابلوه.

### الخصوصية والاختبار
- رفع بيانات السيارة إلى Cloudflare متوقف في هذا الإصدار. تظل الموافقات والدفعات المعلقة محفوظة محليًا ما لم تُلغَ الموافقة.
- اختُبرت الترقية من الإصدار الموقّع 2.16.19 والاستعادة المتكررة على محاكي Android 16 ببيانات تجريبية. دقة الوقود والتوافق مع السيارة وAndroid Auto تحتاج تجربة ميدانية.

### English summary

- In-place upgrade for the original package. SQLite trip history keeps a legacy mirror. A pending close can replay without advancing the odometer twice.
- Startup idle uses fresh stationary speed and RPM observations at or below 1000 RPM for two seconds. Heat and electrical alerts remain independent.
- Review fuel calibration evidence and prior out-of-sample errors. Full-to-full intervals require pump litres, actual odometer readings, paired distance within 90–110%, and valid time coverage including idle. Payment and price are references only.
- Preserve old records and exclude stale estimates after coverage gaps. Added stricter reply validation, provenance in recordings and backup checks.
- Remote vehicle uploads remain paused. Existing consent and pending batches are retained unless revoked. No new remote records are collected in this version.

## 2.16.19

### Recording and fuel
- Measure connected time with a monotonic clock across connected intervals. Keep it separate from speed coverage, movement and idling. Reset integration at disconnects and ignition pauses.
- Prioritize speed, RPM and air flow even with a focused panel. Timestamp standard responses at receipt. Integrate speed and MAF-based fuel independently over intervals up to five seconds. Longer gaps stay uncounted. Use recent GPS speed when available on delayed speed replies. No new location permission.
- Log sensor age in milliseconds before the optional route columns. Expire old values, avoid filling an intentionally blank fuel estimate from stale air flow and distinguish unknown speed from stopped fuel.
- Skip adaptive dashboard learning over intervals with less than 90% speed or paired fuel coverage. Preserve the manual range reference, prior learned adjustment and reserve setting.

### Trip review
- Open My trips and select a recording. Review coverage, gap counts and missing seconds per recorded sensor, including missing readings and intervals over two seconds. Old files can contain repeated values without sensor timestamps.
- Recalculate saved CSV files on open without changing source files, drive history, maintenance mileage or the original fuel ledger. Compare recorded speed distance and filtered GPS distance against a locally entered dashboard trip distance. GPS can be partial.
- Separate estimated moving, stopped (below 3 km/h) and unclassified fuel. Jump from first recorded coolant and CVT temperature milestones to the synchronized charts. These milestones are descriptive, not safety limits.
- Switch map colors between speed, fuel flow in L/h, coolant and CVT. Grey marks unavailable values. Automatically compare duration and consumption with up to five earlier recordings among the last 30 for the same car with nearby endpoints, similar distance and at least 90% coverage. Matching endpoints do not guarantee an identical route.
- Vehicle details now shows a live adapter health panel with recent polling round times, slow rounds, response rate, sensor ages and upload queue counts.

### Background sync
- Capture opted-in snapshots from the connection session even when the dashboard is hidden. Queue minute batches and flush on disconnect. Retry unacknowledged batches using Android's network-constrained job, including on restart. The in-memory unfinished minute may be lost if the process is killed.
- Queue eligible drive summaries on completion under the existing optional records consent. Send trip start/end separately from the time of summary creation. Keep local receipt states for recent original trips. A summary acknowledgement does not certify every live sample. No retroactive upload or GPS coordinates in telemetry.

## 2.16.18

- Compare two saved recordings in My trips. Original trips whose start and finish are each within 500 metres of the current endpoints appear first when GPS is available. Compare duration, distance, estimated fuel, fuel coverage, consumption and mean temperatures. Nearby endpoints do not guarantee identical routes.
- Tap the synchronized speed, RPM and estimated fuel flow plots to seek on the replay clock. Each series has its own scale. Missing data and breaks between recordings interrupt the lines.
- Open Weekly report in My trips or Vehicle details for the current vehicle's last seven calendar days and the preceding seven. See driving and idle time, distance, estimated fuel, fuel coverage, cold starts and recorded time at or above 100 °C for coolant and CVT. The report uses saved drive history, so replay edits do not double count trips.
- Vehicle details shows a time-stamped snapshot offline. The app saves fresh available sensor readings locally every five seconds during real connections. No GPS is included in the snapshot. Demo and replay do not replace it.
- With driving alerts and notification permission enabled, a recording warns once when a previously reporting sensor stays unavailable for 15 seconds after its freshness window. The warning resets after recovery. Intentional diagnostic pauses are excluded.
- Re-enter the dashboard range and matching average after at least 10 recorded kilometres to refine the estimate. Comparable intervals adjust future range consumption by at most 20 percent relative to the unadjusted estimate. The reference is per vehicle. Fill-ups, manual fuel-level resets or clearing the reference start a new learning period. The adjustment does not change fuel litres or reserve warnings. The instrument cluster is not read directly.
- Includes the temperature charts and dashboard reference controls first distributed locally in 2.16.17.

## 2.16.17

- Open My trips and scroll below the live readings for a temperature chart. Tap the chart to seek. Coolant, CVT fluid and engine oil use separate colors. Lines break at missing samples, recording boundaries and gaps longer than two seconds.
- See each sensor's minimum, arithmetic mean and maximum in Celsius for the selected trip, including merged and split views. Missing samples do not count as zero.
- Set a dashboard range reference in kilometres and its average consumption in L/100 km from Vehicle details, the gauge or the reserve dialog. Both estimates update with recorded fuel and matching distance. Enter the corresponding trip distance for a cumulative average, or leave it blank to use a 100 km starting weight. Reset the reference after resetting the trip meter. Personal reserve warnings remain independent. It cannot account for driving while disconnected or reproduce changes in the car's own estimate.
- The reference is stored per car. Update it after an unrecorded drive. Recording a fill-up or resetting the fuel gauge bars clears it. Changing the reserve warning leaves it intact.

## 2.16.16

- Open Vehicle details while parked and select Honda engine oil temperature test. The optional read-only test checks standard PID 015C and Honda request 222666 at DA10, DA0E and DA11.
- Correct both Honda engine oil offsets to data bytes 11 and 14 after the reply header. Incomplete replies cannot produce candidate temperatures. The test distinguishes no reply, module refusals and uncertain values.
- The available 2025 ZR-V sample lists all three Honda requests as unsupported. Unverified candidates stay out of the dashboard, warnings and trip history. Standard engine oil readings remain available where supported.

## 2.16.15

- My trips now supports manual selection and chronological merge, review before applying, unmerge and undo of the last edit. Edits are private to this installation. Original recordings and drive-history totals stay unchanged.
- Smart merge suggests consecutive whole recordings from the same known vehicle with a gap under 30 minutes and endpoints less than 500 metres apart. Both limits can be changed. Unknown vehicles require manual review. Known different vehicles and overlapping recordings cannot be merged.
- Tap a map point or move the replay timeline, then confirm Split at current time. A shared boundary preserves the measured intervals on both sides. Playback skips breaks between recordings. Each break has its own jump control. Dashed lines indicate gaps in GPS coverage.
- Recalculate distance, average speed, estimated fuel, fuel consumption and cost at the current configured petrol price. Inter-recording gaps do not contribute distance or fuel. Consumption uses intervals with both speed and fuel data.
- Export replay readings and coordinates as CSV, including a part number. GPX and KML preserve separate GPS segments. Location data is included when recorded.
- Separate engine coolant, transmission fluid and engine oil temperatures in live and recorded views. Missing readings are identified explicitly. Engine oil temperature requires PID 5C. Estimated oil life remains separate.
- Use the Honda ZR-V TCM request 222301 and validated data byte 26 with paced multi-frame reads, adapter restoration and stale sample checks. Continue polling while recording. No missing values are reconstructed for older trips.

## 2.16.14

- Open My trips from the bottom bar or select View trip and route from a saved drive. Existing CSV recordings work without importing them again.
- Replay the path offline, zoom, pan, tap a point to seek and optionally load OpenStreetMap streets. A and B mark the first and last valid positions. Speed bands and estimated braking, acceleration and stop events help review the drive.
- Play at 1× to 16×. Review speed, RPM, coolant, CVT and fuel by interval when available. New recordings include CVT temperature and estimated fuel flow when sampled. Older files can use MAF for fuel estimates.
- Export route coordinates to GPX or KML using the Android file picker. Gaps in GPS over ten seconds split the exported track. No location permission is required for playback.

## 2.16.13

This release combines the 2.16.10–2.16.12 development builds and the 2.16.13 feature pilots. Tap the dashboard status card or **Vehicle details and records** while parked to explore the new tools.

### Before updating

- Back up your records before installing **ZR-V-Health.apk**. The package and signing certificate match 2.16.9.
- Sharing starts off after upgrading. Route recording requires a fresh choice even if location access was already granted. Review both settings separately.
- Keep sharing off until the matching telemetry server migration is complete. This release includes the server changes in source. Publishing the APK does not deploy them.

### 2.16.13 · Vehicle tools and records

- Choose a paired adapter or try a clearly labelled sample drive. Inspect the source and age of core engine readings, including missing or unsupported values.
- Review full and partial fill-ups, estimated cost per 100 km, differences between predicted and actual fills, and median absolute error with its sample count. Correct the latest fill volume while retaining the earlier amount.
- Review the next service, mileage correction and service history. Log past maintenance with cost or snooze the in-app reminder for seven days.
- Distinguish incomplete scans from scans reporting no codes. Preview stored, pending and permanent engine codes and available freeze-frame readings before sharing a workshop report. The preview excludes VIN, routes and personal notes.
- Review the last drive, estimated fuel, recording time and gaps over two seconds. Remove location from a local recording while keeping sensor readings. Existing backups and exports are unaffected.
- Preview selected car-screen values from the phone. Physical head-unit validation remains open.

### 2.16.12 · Dashboard and bilingual input

- Move Connect and vehicle status higher on the dashboard. Show estimated distance before reserve and identify default consumption assumptions.
- Label privacy and advanced controls, enlarge touch targets and reduce repeated accessibility announcements.
- Accept Arabic, Persian and Latin digits and supported decimal separators. Keep invalid forms open, flag ambiguous values, and ask before saving unusually large fills or lower odometer readings. Offer immediate local undo on fuel and odometer forms.
- Cache trip history by vehicle and share CVT polling across dashboard updates.

### 2.16.11 · Fuel, vehicle records and telemetry

- Include the current drive in remaining fuel, checkpoint consumption and use the same reserve calculation on the phone, car screen and alerts. A first partial fill no longer assumes an empty tank.
- Separate fuel, odometer and maintenance records by vehicle. Keep ambiguous older records unassigned until the owner chooses a vehicle. Add ownership records and validation to manual backups.
- Expire stale CVT readings and isolate simulated trips from saved trip totals.
- Add a bounded upload queue, network retries, byte-aware batches, rejection handling and pending counts. Exclude queued data and sharing state from automatic backups.
- Add stable event IDs, retry deduplication, database migrations, counter reconciliation and payload checks. See [telemetry rollout instructions](https://github.com/moustafamagdi/fork-zrv-health/blob/v2.16.13-build21613/telemetry/MIGRATION.md).

### 2.16.10 · Critical corrections

- Prioritize active vehicle warnings over warm-up messages and account for missing or stale inputs.
- Separate automatic drive recording from route saving. Manual stop now lasts through the drive.
- Require explicit opt-in for sharing, with a separate choice for trip, fuel and service records. Turning sharing off cancels uploads and discards pending data. It does not erase data already received by the server.
- Restore the Gradle wrapper and add release checks for source revision, package, version, certificate, APK digest and upgrade behavior. The historical 2.16.9 tag did not match its APK and has been left unchanged.

### Build and verification

- Version **2.16.13** · build **21613** · package `com.moustafamagdi.zrvhealth`
- [Source commit d978b72](https://github.com/moustafamagdi/fork-zrv-health/commit/d978b72d90c0c790e8d8d467478fab6251d006eb)
- APK SHA-256 `18067ca7b7ba21b548426378fe0d0387f4ca9a18284755c301413296daf4149a`
- Certificate SHA-256 `c9dc3ceb18da5e047615795eb1b78d4caeed585490582646d47e76105f72ee44`
- Local verification passed 646 Android JVM tests, five release and telemetry tests, and an Android 16 emulator upgrade from 2.16.9. Release lint reported zero errors and 394 warnings. Real vehicle and physical Android Auto testing remain outstanding.

## 2.16.9 (20 December 2026)

- Phone diagnostics cards: text no longer moves/ghosts while updating or scrolling. Root cause: writers set the full summary text first and the collapse ran 200ms later, so every live update flashed the full RTL text and reflowed the card. Writers now go through a state holder that only ever renders the visible lines, with fixed line height/minimum height and updates paused while scrolling.
- Arabic UI audit: strings complete (428/428); hardcoded reading labels now translated (Gearbox temp → حرارة الفتيس and all manufacturer/enhanced reading names), and MakerLive/enhanced labels pass through localization at display.
- Android Auto cards redesigned to use both rows: large grid items (3 + 3 instead of 5 cramped + 1), shorter titles, fuel card shows percent first with litres/range on a short second line instead of truncating, speed shows GPS on its own line.

## 2.16.8 (20 December 2026)

- Diagnostics card text ghosting reduced (render only on visible change, coalesced updates, stable minimum height); Android Auto fuel card shows the estimated level instead of unsupported.

## 2.16.7 (20 December 2026)

- Android Auto readings are cards again (GridTemplate) instead of list rows, within the host limits learned on the real head unit: every GridItem carries its mandatory icon, at most 6 cards (5 readings + trouble codes, trimmed to the host grid content limit), header APP_ICON plus one strip action = 2 actions, fixed card titles with only card text changing, updates throttled to once a second and only on change.

## 2.16.6 (20 December 2026)

- Android Auto fix for the exact head-unit error `IllegalArgumentException: Action list exceeded max number of 2`: the dashboard template had header APP_ICON plus two strip actions (Codes, Connect/Stop) = 3 actions. Now header plus one strip action (Connect/Stop); trouble codes moved to a clickable list row (5 reading rows + codes row = 6, the host list limit). Audited all car templates: dashboard 2 actions, codes screen BACK + Read again = 2, fallback message APP_ICON only = 1.

## 2.16.5 (20 December 2026)

- Android Auto screen simplified to a plain text ListTemplate with visible diagnostics: session/template events logged on the phone under the Fix Android Auto button and uploaded as `android_auto` telemetry; fallback message shows the exception type and cause.

## 2.16.4 (20 December 2026)

- Android Auto fix: screen showed "Open the app on your phone" even with phone app open. Cause: 2.15.3 text-only GridItems have no image, GridItem.build() requires one and threw, so fallback message always rendered. Tiles now carry small static vector icons (cached), still 1s throttled text-only updates.

## 2.16.3 (19 December 2026)

- Hotfix for the actual 2.16.1 launch crash (confirmed by crash report): `UnsupportedOperationException: Chip does not support multi-line text`. Material Chip extends Button, so button normalisation set `maxLines = 2` on graph/style chips and threw during launch layout. 2.16.2's guard stopped the crash but aborted normalisation at the first Chip and left sheet normalisation unguarded. Chips are now excluded and each button is guarded individually, so traversal always completes.

## 2.16.2 (19 December 2026)

- Hotfix: app could fail to open after 2.16.1. Removed the global-layout listener that re-normalised buttons on every view-count change during launch (layout loop), stopped mutating button layout params at runtime, and guarded card-text setup so it can never block launch. Button/card appearance unchanged.

## 2.16.1 (19 December 2026)

- Button layout fixed across all cards and sheets: equal-height aligned rows, consistent 56dp min height and padding, centred labels capped at two lines so Arabic and English fit without uneven wrapping.
- Card text shortened everywhere, values first: health, fuel, maintenance, probe and battery summaries collapse to their first three lines with a bilingual Details toggle to expand the rest on demand.

## 2.16.0 (19 December 2026)

- Android Auto fix: a "Fix Android Auto" button in the updates row sends the currently installed APK to King Installer (com.example.kinginstaller) so it reinstalls as if from the Play Store and appears on the car screen; if King Installer is missing it explains and links its releases page, with a share-sheet fallback. Updates now have two paths: the normal auto-update, and an "Android Auto update (King Installer)" option in the update dialog that downloads the update and hands it to King Installer, since a normal self-update rewrites the install record and the app vanishes from Android Auto again.

## 2.15.4 (19 December 2026)

- The release APK is now named `ZR-V-Health.apk` instead of `OBD2Reader.apk`. Auto-update accepts the new name first, then the legacy name, then any `.apk` asset; the release-page fallback probes both names. This transitional release also carries a legacy-named copy so older installs whose fallback URL is fixed still update.

## 2.15.3 (19 December 2026)

- Android Auto crash fix: the car screen showed "unexpected error" and flickered in and out on a real head unit. The screen now uses one fixed grid of 6 text tiles (fixed titles/actions, only values change), no bitmap tiles, updates throttled to once a second and only when values changed, safe "—" defaults while disconnected, and a plain fallback template instead of crashing. Host validation accepts all hosts (the library sample allowlist can reject real head units for sideloaded installs), session start-up steps are individually guarded, and the codes list is capped without bitmap plates.

## 2.15.2 (19 December 2026)

- Fuel reserve logic: the dashboard strip and fuel card now show both the full-tank range and the usable range before the reserve (the car's own range display, 615 km vs the app's 707 km full-tank, excludes a reserve; the 92 km gap at about 8 L/100 km implies the car holds back roughly 7.4 L, about 1 bar). Reserve size is configurable in dashboard bars (default 2 of 8 bars = 14.25 L, the safer planning figure) from the new Reserve button in the fuel card. Warning «فول قبل الاحتياطي / Refuel before the reserve» on the dashboard and fuel card, plus a once-per-state-change notification (also on Android Auto), when usable range falls to 80 km, and again once inside the reserve. Bilingual.

## 2.15.1 (19 December 2026)

- Fuel prediction validation in the fuel card: shows how many litres the next full fill is predicted to take (57 L tank minus estimated level), records that prediction at each fill-up entry, and compares it with the litres the pump actually delivered — last-fill accuracy and error %, mean accuracy over full fills, and recent prediction history. The existing full-tank calibration adjusts the consumption factor from that error. Bilingual.

## 2.15.0 (19 December 2026)

- Ready-to-drive card on the main screen: tells you when to move off from coolant temperature, CVT temperature, idle RPM settling, charging voltage and fuel mixture (trims/lambda when available). States: wait a moment (fast idle), move off gently (no long idle warm-up needed; avoid hard acceleration until coolant is about 70 °C and the CVT is warming), fully warm, and caution for low charging voltage or an off mixture. Bilingual.

## 2.14.1 (19 December 2026)

- Maintenance profiles in the maintenance center: Gulf/hot countries (default; engine oil every 10,000 km or 6 months, shorter time intervals for filters/fluids/battery) vs normal countries (engine oil 10,000 km or 12 months). Selecting a profile applies its intervals to all items, keeping last-done records; items remain individually editable.
- Throttle, engine load, manifold pressure and timing advance now reach live data and graphs on the ZR-V: clone adapters can return only the first frame(s) of a multi-PID answer (RPM and speed arrived, the rest were silently dropped), so any reading missing from a multi-PID answer is now asked for on its own, and several-at-a-time polling switches off for that connection if a single request succeeds. Mixed framed/unframed answers are no longer discarded.

## 2.14.0 (19 December 2026)

- Simpler app: the Dashboard now shows only the essentials — OBD/GPS speed, RPM, coolant, estimated fuel, a new CVT temperature / consumption / oil-life strip, the readings-sharing toggle and language. Duplicates and rarely used items (live-data list, driving score, trip recording buttons, demo car, compass, theme/car switchers) and all advanced features (Honda PID probe, deeper checks, address scan, custom readings, raw adapter log, VIN, battery card, settings groups and the Graphs tab) are hidden behind one «متقدم / Advanced» toggle on the Dashboard and Diagnostics pages. Nothing was removed and no data is lost; the toggle is remembered. Header strips now show values only (explanations moved off the Dashboard). Every drive is recorded automatically on connect, route included, with no tap; the route file stays on the phone and coordinates are never uploaded.

## 2.13.1 (19 December 2026)

- Dashboard fuel and coolant tiles no longer show N/A when the data exists: the fuel tile shows the estimated level percent (the ZR-V reports no fuel-level PID), and coolant falls back to the PID 67 sensor reading when PID 05 is silent. Audited all dashboard tiles: ambient/oil temperature remain genuinely unsupported on this car.

## 2.13.0 (19 December 2026)

- GPS speed beside OBD speed on the dashboard, with a correction factor calibrated from the median GPS/OBD ratio at steady speeds above 40 km/h and a corrected speed. Location permission is used for speed only: coordinates are never stored or uploaded; only speed values are recorded in trips/telemetry. Measured example: OBD 85, GPS 88, dashboard 90 km/h (factor about 1.035).
- Estimated fuel level on the dashboard (litres, percent, range) anchored at the last full fill-up (57 L tank) minus integrated consumption, with manual correction by dashboard bars.
- ZR-V live-data fix: confirmed-supported PIDs (throttle, load, manifold, timing, boost, module voltage) are polled even if the supported list is truncated; battery voltage comes from PID 42 instead of uncalibrated adapter voltage. Genuinely unsupported ambient/oil temperature stay marked unsupported.
- Telemetry sharing toggle moved to the top of the dashboard, clearly labelled. Android Auto screen shows GPS/corrected speed under OBD speed; sideloaded installs need developer mode + unknown sources in Android Auto settings on the phone.

## 2.12.1 (19 December 2026)

- Fixed false module trouble codes (e.g. identical 76-code lists on PCM and TCM): module replies are now read with headers on and verified against the module's own reply address, the UDS/KWP payload must start with the exact service echo with whole records and a plausible count, identical broadcast lists are deduplicated, and the raw reply is logged/uploaded for debugging.
- Charging-voltage alerts/health now use PID 42 (or plausible ATRV only); implausible >15.5 V uncalibrated adapter readings are suppressed, fixing false "Charging voltage high 17.2 V" warnings.
- Telemetry now uploads every data source under the same opt-in anonymous ID: address-scan ECUs + module DTCs, DTC reads/freeze frame, cleared-code counters, readiness, calibration IDs, self-tests, car scan, enhanced/custom readings, module info (VIN excluded), battery checks, trips/driving scores/g-force, and user-entered fuel/maintenance/odometer/oil-calibration entries; dashboard gained a kind filter.
- Faster "Search every address": silent-address wait halved (ATST 0D, ~52 ms), sweep setup/teardown once instead of per block, known and previously-answering ECUs asked first with the discovered addresses cached per car, and progress now shows asked/total count.

## 2.12.0 (19 December 2026)

- Honda PID probe page scrolling fixed; engine oil-life calibration from the car's remaining-km display; CVT oil-life estimate from accumulated CVT temperature.

## 2.11.1 (18 December 2026)

- Prominent العربية | English language toggle in the dashboard top bar: one tap switches immediately (RTL/LTR follows), the choice persists, and the settings entry remains available.

## 2.11.0 (18 December 2026)

- Arabic RTL fix: bundled Latin fonts no longer forced on Arabic text (they clipped the first/rightmost letters of headings and cards); Arabic now uses the system font with correct shaping, no letter-spacing, and heading start padding.
- Automatic updates from GitHub Releases of moustafamagdi/fork-zrv-health: checked on launch and manually in settings, with release notes, in-app APK download and installer hand-off (install-permission flow included). Version code is now derived from the version name so newer releases always install as updates.

## 2.10.2 (18 December 2026)

- Complete Arabic translation audit: trip summary, driving-score parts/styles, live-data PID labels, connection status, dashboard/graphs/widget/car screens, settings, diagnostics and dialogs now follow the chosen language; RTL date and /100 score layout fixed.
- Odometer: 28,340/28,378 relabelled unknown counter (dash is over 31,000 km); real odometer bytes are in the truncated reply tail.

## 2.10.1 (18 December 2026)

- Full Arabic/English switching including ZR-V health card, fuel/maintenance center, Honda PID probe, telemetry opt-in and inference messages (RTL/LTR follows the chosen language).
- Expanded opt-in telemetry: probe and live-data sessions record all standard Mode 01 readings the car reports (with supported/unsupported PID lists), all Honda candidate PIDs raw + decoded, DTCs, adapter/protocol, app version, car profile, start/end context, duration and inference scores; batched upload; dashboard shows reading kinds, per-PID counts and PID filtering per session/install.

## 2.10.0 (18 December 2026)

- Long Honda replies: adaptive timing off, max adapter timeout, three flow-control pacing attempts, frame-count logging; odometer candidate from truncated reply; CVT temperature confirmed.

## 2.9.0 (18 December 2026)
- **ZR-V Health improvement update from the 2026-12-18 in-car probe.** CVT temperature: the r29/d26 candidate (33 °C at coolant 51 °C) is now primary and r26/d23 (-40 °C) is labelled rejected/low-confidence, with one unified r/d naming in the probe, telemetry inference and dashboard. Cluster-ECU probes (odometer, fuel litres, ambient, range, Maintenance Minder) confirmed NO DATA on this car: labelled advanced/no-response and never retried. Paced ISO-TP flow control (ATFCSD 30010A) plus truncation labelling for the 31-byte ECM/TCM replies, so odometer/misfire tails are no longer silently lost. Knock candidate moved to data byte 10 (0.494 on the real frame) and battery-voltage candidate to data byte 6 (14.45 V vs PID 42 14.34 V), both labelled unconfirmed; direct-injection fuel pressure no longer shows implausible values. Service-06 misfire parsing fixed to the CAN TID/UASID/value/min/max layout (real frames decode to 0/1, not 9216). Telemetry fix: candidate pid names now fit the Worker contract (the 18-char sensor name silently dropped every readings batch — sessions arrived, readings stayed 0), raw hex kept to 256 chars, and upload only counts a session sent when the server confirms every reading row was inserted. Opt-in anonymous telemetry remains off by default.

## 2.8.1-telemetry (18 December 2026)
- **ZR-V Health Honda probe: paced flow control + truncation labelling.** The first in-car probe run showed the generic ELM327 v2.1 clone dropping the tail of every long ECM/TCM reply (stopping at 31 data bytes, before the odometer and misfire bytes), so the probe now asks the module for one ISO-TP frame at a time with a 10 ms separation (ATFCSD 30010A instead of unlimited). A reply that still stops short of the bytes its decoder needs is now labelled الرد اتقطع (the reply was cut) with the received/needed byte counts, in the row and the shared log. CVT temperature still shows both byte candidates. Includes the opt-in anonymous telemetry from 2.8.0-telemetry (off by default).

## 2.7.1-probe (18 December 2026)
- **ZR-V Health experimental Honda PID probe (تجريبي).** A parked-car, read-only diagnostic pass on the Diagnostics page over Honda's manufacturer readings recorded for the petrol ZR-V (odometer, fuel level in litres, CVT fluid temperature candidates, misfire counters, knock control and more, plus standard service-06 misfire monitors), showing each answer's status, decoded candidate value and raw hex, with a shareable log. Live polling pauses during the probe and normal adapter addressing is restored after every request. Vehicle data definitions from the OBDb (obdb.clutch.engineering), licensed CC BY-SA 4.0.

## 2.7.0 (18 December 2026)
- **ZR-V Health v2: fuel use and maintenance center (Arabic).** Estimated fuel consumption calculated from the MAF sensor (66) and lambda — instant L/100 km, litres and average per trip, idle fuel, estimated cost at a user-entered price per litre, and calibration against full-tank fill-ups (the car reports neither fuel rate nor fuel level, so this is labelled an estimate until calibrated). A maintenance center with a user-entered odometer advanced by recorded trips, editable service intervals (placeholders, not Honda factory specifications), due/overdue status, service history, and an estimated oil-life percentage adjusted by recorded cold short trips, idling, high load/boost and hot coolant.

## 2.6.0 (18 December 2026)
- **ZR-V Health.** First version of the fork for the petrol Honda ZR-V 1.5 turbo: Arabic health summary (trouble codes, coolant, charging voltage from PID 42, fuel trims, lambda), metric units and the ZR-V profile by default, and the newer standard readings the car reports — MAF sensor (66) and intake-air sensors (68) now stand in for MAF airflow and intake air, and boost pressure (70) and wastegate position (72) can be graphed.

## 2.5.36 (16 December 2026)
- **Gearbox temp on many more makes.** The transmission fluid temperature you could graph and put in a Dashboard readout on a Subaru now works on Ford, Lincoln, Mazda, Toyota, Lexus, Holden, Chevrolet, GMC, Cadillac, Buick, Nissan, Infiniti, Hyundai, Kia, Genesis, Honda and Acura too, using the same reading Enhanced diagnostics already showed on those cars. Choose your car, then find Gearbox temp under Engine in Graphs → Add a graph, or pick it for a readout in Diagnostics → Dashboard readouts.
- **Newer cars of those makes.** Makers often moved the reading on newer models, so the app now also knows where to find it on 2018 and later Toyotas and Lexuses (Camry, Corolla, RAV4, Kluger, HiLux, LandCruiser 300 and others), Toyota and Lexus hybrids, the GR Yaris and GR Corolla, Ford hybrids (such as the Escape and Kuga hybrids), 2022 and later Chevrolet and GMC trucks, and the 2016 and later Honda Civic. These show in Enhanced diagnostics as well.
- **New makes.** Jeep, Ram, Chrysler and Dodge from about 2012 (Wrangler, Gladiator, Grand Cherokee, Cherokee, Compass, Renegade, Ram 1500 to 3500, 300, Challenger, Charger, Durango and others), plus the Wrangler JK, Journey and Grand Caravan with their older gearboxes; the Alfa Romeo Giulia and Maserati Ghibli; Mercedes-Benz with the 7- and 9-speed automatics; Peugeots with the EAT6 and EAT8 automatics; and the 2022 and later Mitsubishi Outlander.
- **Also tried, marked unconfirmed.** Citroën, DS, and 2019 and later Opels and Vauxhalls use the same gearboxes as the Peugeots, so the app tries Peugeot's number on them, but no owner has recorded their answers yet. On the 2013 and later Range Rover, it has been recorded on that one model only. Enhanced diagnostics marks both as unconfirmed.
- **Where they come from.** Apart from the unconfirmed ones, each one matches answers owners recorded from their own cars of that make, and the app tries each number known for your make and keeps the first your car answers. Cars that don't report it, including most manuals, show N/A. Volkswagen-group cars, BMWs, Volvos and some others aren't included yet: either owners' lists disagree on how to read it, or the adapter would need to talk to the gearbox in a way the app doesn't support yet.

## 2.5.35 (16 December 2026)
- **Subaru transmission temperature on Graphs and the Dashboard.** With a Subaru chosen as your car, Gearbox temp (the transmission fluid temperature: the CVT fluid on CVT automatics) is now one of the readings you can graph (Graphs → Add a graph, under Engine) and one you can pick for a Dashboard readout (Diagnostics → Dashboard readouts), in °C or °F. It's the same transmission fluid temperature Enhanced diagnostics already showed: the app tries each number Subarus have been found to use for it and keeps the first your car answers. While it's on screen it's read every two seconds, which is plenty for a temperature and doesn't slow your other readings down. Cars that don't report it, such as manual Subarus, show N/A. Other makes don't see it.
- **Record drive is back on the Graphs tab.** It sits under Saved drives as before, and now it's always there: greyed out until you're connected, then ready to tap. Before, it only appeared once the app was connected to the car, so it looked as if it had gone. On the Dashboard it still shows once you're connected.

## 2.5.34 (15 December 2026)
- **Three new layouts.** **Atomic gauges** is a 1950s dashboard: a cream-and-teal speedometer with an atom behind the needle, the speed in three glowing number tubes, the engine speed as a glass tube that fills towards the hatched redline, and your three readings on little cream panel meters. **Field unit** is a rugged wrist computer: an amber screen in a screwed-together casing, the speed inside a ring of segments that light up with the revs, and a reading in each corner of the screen. **Field unit Mk II** has the same casing with a green screen, a needle speed dial with the revs inside it, and your readings as a list with level bars, with an OK or HIGH beside readings that have a warning level. The Field units show a fourth reading too: throttle body (or engine load if it's already one of your three). Each of the three keeps the same look by day and by night, so with day and night switching on it stays as it is.
- **A new Style list.** It now shows one row per layout, each with a picture of it, so you can see what you're picking. Tap a layout to switch to it; its colours then show under it (the seven liveries under Classic, or Day and Night for layouts that have both), and tapping one picks it. With day and night switching on, a Day and Night switch at the top sets either style, and a sun and a moon mark the two looks it switches between.
- **Throttle is now Throttle body.** It shows how far the throttle body is open, exactly as the car reports it, so with your foot off it usually reads somewhere around 10–20% rather than 0%. Since 1.7.4 the app had measured it from your car's closed position instead, which read 0% at idle but wasn't the throttle body's real opening. The new name is used everywhere: the Dashboard, Graphs, Android Auto, freeze frame, the adapter log and new recorded drives. The driving score uses the same reading, so its brisk and full-throttle counts can come a little sooner than before. The closed positions the app had learnt for each car are cleared, and old backups no longer bring them back.

## 2.5.33 (14 December 2026)
- **New: a compass strip on the Dashboard.** A thin strip under the title shows which way you're heading, with N, NE, E and so on sliding past as you turn. While you're moving it follows GPS, which is steady and isn't thrown off by the car. When you stop, GPS can't tell which way the car faces, so the phone's own compass takes over, and the strip says Phone compass. Tap the strip to let it use GPS or to hide it, or turn it off under Diagnostics → Display and readings → Compass strip. It works in every style.
- **Your location still isn't saved.** The compass strip only uses your position to know which way you're going, while the Dashboard is on screen. Nothing is kept or sent anywhere. Letting the strip use location doesn't start saving the routes of recorded drives: the app still asks about that when you record, as before. And there's a new switch, Diagnostics → Car and connection → Save routes of recorded drives, so you can stop saving routes and still keep GPS on the compass.
- **Geely Boyue and Binyue are easier to find.** In Choose your car, the Model box now also finds a model by the other names it's sold under. For Geely, type Azkarra, Atlas Pro, Boyue Pro, Boyue X, Boyue L, Boyue Cool, Cityray or Emgrand X7 Sport to get the Atlas / Boyue, or Binyue Cool or Binyue L to get the Coolray / Binyue. The Atlas / Boyue's engine list now has the 1.5 turbo from 2019 (as in the Azkarra) and the 2.0 turbo from 2022, and the app recognises Geely VINs starting LB3 or Y4K as well as L6T.

## 2.5.32 (12 December 2026)
- **"Same route as last time" shows up sooner.** When a drive summary opens, the app used to read up to 60 of your older recorded drives from start to finish to find one on the same roads. Each recorded drive now keeps a small outline of its route beside it, made the first time it's needed, so the check reads those instead. The outline stays on your phone with the drive, isn't included in backups, and is deleted with the drive.
- **Less work when the app opens.** It used to build all seven dashboard styles every time it opened, then hide the six you weren't using. Now it builds only the style you've chosen. Changing style works just as before.

## 2.5.31 (11 December 2026)
- **New: Faster live data (optional).** A new switch under Diagnostics → Car and connection, off to start with. On newer cars that use CAN (most from 2008 on), the app then tells the adapter how many answers to expect, so it hands each one over without pausing to see if more are coming, and readings can update more often. If an answer ever comes back with fewer readings than the normal way gives, the app asks again the normal way at once, so you never lose a reading, and if your adapter doesn't handle it, the app stops using it by itself. Older cars aren't affected.
- **Live data arrives sooner with most Bluetooth adapters and Wi-Fi adapters.** The app now picks up each answer from the adapter the moment it arrives, instead of checking for it every few thousandths of a second. Readings can update a little faster, and the phone does less work while it waits. (Bluetooth LE adapters, such as the Veepeak OBDCheck BLE+, already worked this way.)
- **A closed connection is noticed straight away.** If the adapter ends the connection while the app is waiting for an answer, the app now notices at once instead of waiting out the full time limit first.
- **A quicker start after reconnecting.** If the adapter hadn't answered the last question before the connection dropped, the app no longer waits up to a second for that old answer once it has reconnected.

## 2.5.30 (10 December 2026)
- **Record drive on the Graphs tab.** Once you're connected, Record drive now also shows on the Graphs tab, under Saved drives, so you can start or stop a recording while watching the graphs. It works just like the one on the Dashboard.
- **Smoother graphs that use less battery.** The Graphs tab now redraws each chart only as often as its line moves, instead of on every screen refresh, and works out the numbers above each chart only when they change. The line scrolls just as smoothly.
- **A lighter adapter log.** With the log open on the Diagnostics tab, the app now hides your VIN in it once for each refresh, a few times a second, instead of again for every new line, and it does that work away from the screen.
- **A steadier Digital cockpit.** The three glass panels no longer make the whole screen work out its layout again each time a number rolls.

## 2.5.29 (9 December 2026)
- **Easier on your phone's battery.** With the app in the background or the screen off, and no drive being recorded, live data now slows to about five updates a second instead of running flat out for a screen nobody can see. Your drive's score, distance, top speed, g-force and alerts keep working as before, and everything is back to full speed the moment you open the app.
- **The g-force sensor uses less power.** The phone can now bundle its readings while the screen is off, so the app isn't kept busy for the whole drive.
- **A calmer home-screen widget.** Its live numbers now update once a second instead of every 0.4 seconds.
- **Android Auto only sends a new screen when something on it changed.** A steady screen (parked, or cruising with nothing moving) is no longer redrawn and resent to the car five times a second.
- **Fixed: Check for updates could say "No release found".** The app's page on GitHub has a new name, and the backup way the app finds the latest release (used when GitHub is busy) didn't follow it. It does now, and Report a problem opens the new page too.

## 2.5.28 (5 December 2026)
- **Day and night keep your layout.** With Day and night switched on, the app could swap to a style with a different layout, so the whole Dashboard changed while you were driving. Now the day and night styles always share one layout, and only the colours change.
- **A day or night look for every layout.** Race telemetry, Digital cockpit, Cyberpunk, Retro digital and Hairline each get a light day look, and Rally stage gets a dark night look. Day and night switches between a layout's two looks, and you can also pick any of them in Style to use all the time. If you pick a day or night style with another layout, the other one moves to that layout too, and the app tells you.
- **Android Auto keeps the layout too.** When your car's screen is in night mode and your style is a light one, the car now shows the same layout's night look, not a different style.

## 2.5.27 (5 December 2026)
- **Two Hyundai hybrid codes brought up to date.** Hyundai replaced the bulletin the app used for P1441 and P1A77 on the 2021–2023 Santa Fe Hybrid and Plug-in Hybrid, and its newer bulletin names them differently: fuel vapour flow while purge is off, and a starter-generator belt warning. Hyundai says both were often set by mistake and fixed them with a software update, and the app now says so. The 2022–2023 Tucson Hybrid and Plug-in Hybrid get the same two codes.
- **More maker codes for Nissan and Audi.** A CVT input speed sensor code on the 2013–2017 Altima, 2014–2016 Rogue and 2017–2018 Sentra 1.6 turbo, a CVT judder code on the 2018–2022 Kicks, and a throttle control code on 2005–2009 Audi A3, A4, A6, TT and Q7 petrol engines.
- **Codes that cover more cars.** Each from the maker's own newer bulletin: P1C2D on the 2023 Kia Sorento and K5 and the 2023 Hyundai Santa Fe 2.5 turbo, P1467 on the 2020 Silverado and Sierra 1500 2.7 turbo, P1326 on the 2011 and 2013 Kia Sportage 2.4, the CVT judder code P17F0 on the Nissan Kicks, and P1545 on the 2006–2009 Volkswagen Jetta, Golf GTI, Passat and Eos 2.0 turbo.

## 2.5.26 (4 December 2026)
- **Drive history by car.** Each drive now remembers which car it was in. Once your drives cover two or more cars, Drive history has a row of your cars at the top: tap one to see just that car's drives, distance, driving time and score trend, or **All cars** to see them together, each with its car's name underneath. It opens on the car you have chosen.
- **A drive's summary and picture name the right car.** They used to name whichever car was chosen when you opened them, so an older drive in another car showed the wrong one. They now name the car it was driven in. Drives from before this update didn't save a car, so with more than one car they show none.

## 2.5.25 (1 December 2026)
- **Switch between your cars.** A new car button at the top of the home screen, next to the style button, lists your cars. Tap one to switch to it, and the app takes that car's own settings: the car itself, where it was sold, its protocol, its VIN if you typed one in, the adapter you use with it, and its Dashboard tiles, graphs, custom readings and Android Auto readings. Units and styles stay the same for all your cars. **Add a car** opens the car sheet for the new one; **Edit cars** gives a car a nickname or removes it. Code history was already kept for each car. Suggested by a user with five cars.
- **Backups keep all your cars.** A backup now holds each car's settings too, with each car's VIN only if you choose to include it. A Bluetooth adapter stays on the phone it was paired with, as before.

## 2.5.24 (1 December 2026)
- **Transmission temperature for Nissan and Infiniti.** Enhanced diagnostics now shows the CVT or automatic transmission fluid temperature on Nissans and Infinitis that give it, from the transmission computer on most cars up to about 2020, and on the 2021 and later X-Trail (Rogue).
- **Transmission and oil temperature for Hyundai, Kia and Genesis.** Enhanced diagnostics now shows the transmission fluid temperature on older and newer models, and the engine oil temperature.
- **Transmission temperature for Honda and Acura.** Enhanced diagnostics now shows the transmission fluid temperature on Hondas and Acuras that give it. Honda's transmission computer talks a little differently from the engine's, so the app briefly switches the adapter over to ask it, then back.
- **Transmission temperature for Mazda.** Mazda's own cars now show it too, the same way as Fords; the Ford-based Tribute and 2011–2020 BT-50 already had it.
- **Where these readings come from.** Like the other manufacturer readings, these come from owners testing them on their own cars rather than from the makers. Each was checked against answers recorded from real cars before it went in. Volkswagen and Audi readings were left out for now, because owners' lists disagree on how to read the transmission temperature.

## 2.5.23 (30 November 2026)
- **More Subaru CVT and all-wheel-drive readings.** Enhanced diagnostics now reads, from Subaru's transmission computer, the CVT ratio, the primary and secondary pulley speeds, the torque converter's turbine speed and lock-up duty, and the all-wheel-drive clutch duty, along with the transmission fluid temperature.
- **Subaru transmission temperature on more cars.** It was only asked for where the 2023 and later Outback keeps it, so many 2013–2022 CVT Subarus may not have shown it. Owners have found these readings under different numbers on different Subarus, so the app now tries each number known and shows the first your car answers. Like the other manufacturer readings, they come from owners testing them on their own cars rather than from Subaru, and the app says so.
- **Subaru engine readings, marked unconfirmed.** On the 2014 and later Forester and WRX and the Ascent, Enhanced diagnostics also tries engine oil temperature, a roughness (misfire) monitor for each cylinder, knock correction, cam timing advance on each bank, turbo wastegate, fuel pump and alternator duty, 12 V battery temperature and radiator fan duty. They've only been seen in one owner-made list so far, so the app marks them unconfirmed until they're checked on more cars. Target boost and injector pulse width were left out because their scaling didn't add up.
- **Transmission temperature for GM and Holden.** Enhanced diagnostics now shows the transmission fluid temperature on Chevrolet, GMC, Holden, Buick, Cadillac, Pontiac, Saturn and Hummer cars that give it, from the transmission computer or the engine computer, whichever answers. GM and Holden cars had no manufacturer readings before.
- **Transmission temperature for Toyota, Lexus and older Fords.** Toyota and Lexus automatics now show the transmission fluid temperature, and the torque converter's where the car gives it. Fords that don't answer the transmission temperature the app already asked for, such as the 2002–2010 Explorer, are now asked under the number they use.
- **The odometer stays out of shared adapter logs.** Unless Hide VIN is set to show it in full, an adapter log or reply recording you share or save, and the crash report, now leave out the odometer reading as well as the VIN, from the standard request and from Ford's, Toyota's, Renault's and older Volvos' own.

## 2.5.22 (29 November 2026)
- **More standard readings.** 24 more readings from the OBD2 standard, shown on cars that report them, to graph or put on the Dashboard: absolute engine load, the mixture the engine computer is aiming for, relative and secondary throttle positions, accelerator pedal positions, the commanded throttle, fuel injection timing, engine friction torque, cylinder fuel rate, the gear ratio the gearbox is in, the odometer (in km or miles), AdBlue dosing, and the current of wide-band oxygen sensors that report one. Readings whose scaling isn't published openly, such as turbo speed, boost control, the diesel particulate filter and the NOx sensor, are still left out rather than guessed.
- **One more Subaru code.** U1566, a Multi-View system data fault, on the 2023–2025 Legacy and Outback, 2023–2024 Ascent, 2024 Impreza and Crosstrek and 2025 Forester. Subaru's own bulletin says it can be set falsely and is fixed by an infotainment software update.

## 2.5.21 (29 November 2026)
- **Fixed: the app could close while connecting.** With some adapters (reported with an OBDLink LX on a 2017 Mercedes-Benz E 43 AMG), the app could close during the protocol search. A problem inside the connection now ends it with a "Couldn't connect" message instead of closing the app, the background connection service no longer gets the app closed when Android refuses or delays it, and a protocol the adapter is too busy to switch to is skipped instead of ending the search.
- **Crash report.** If the app ever does close unexpectedly, the next time it opens it offers a report you can save or share with the developer: the error, your phone and Android version and the adapter log, with no VIN in it. Nothing is sent unless you choose to, and the report is deleted afterwards.
- **More maker codes for GM, Jeep, Dodge, Ram, Alfa Romeo and Mercedes-Benz.** 40 more manufacturer-specific codes, each explained only for the models, years and engines the maker's own service bulletin names. Chevrolet, GMC and Cadillac: fuel pump, coolant valve, gear range and network codes on the Silverado, Sierra, Tahoe, Suburban, Yukon and Escalade with the 3.0 litre Duramax diesel, stop/start battery monitoring codes on many 2020–2023 models, network codes that GM says can be ignored when they're only stored as history, an EVAP purge pump code on the 2019 Silverado and Sierra 2.7 turbo, and sensor circuit codes on the Colorado 2.5. Buick: the stop/start codes on the Envision. Jeep: plug-in hybrid (4xe) codes on the Wrangler and Grand Cherokee, a torque converter code on the 2024 Wrangler 3.6, and stop/start switch and torque signal codes on the 2016–2017 Grand Cherokee. Dodge: the stop/start switch code on the 2016–2017 Durango, and the torque signal code now also covers the 2017 Durango. Ram: a torque converter code on the 2022–2023 1500 3.6, and two gearbox codes on the 2015 1500 3.6. Alfa Romeo, first maker codes: EVAP purge, air-conditioning relay and LIN bus codes on the 2.0 turbo Giulia and Stelvio. Mercedes-Benz, first maker codes: two fuel injector adjustment codes on 2.0 turbo models, which Mercedes-Benz links to exhaust valve wear.

## 2.5.20 (28 November 2026)
- **More maker codes for Nissan, Infiniti, Honda and Acura.** 23 more manufacturer-specific codes, each explained only for the models, years and engines the maker's own service bulletin names. Nissan: network (CAN) communication codes on many Nissan models from 2005, including the Leaf, Pulsar (Sentra), Juke, Murano, Pathfinder and GT-R, Leaf codes for restart being blocked, quick charging and the power delivery module, a G sensor code and an ABS unit setup code, driver-assist codes for the speed signal, ABS link, camera aiming and rear sonar, and NOx sensor codes on the 2016 Titan XD diesel. Infiniti: the same network codes, a variable compression code on the 2019 QX50 and a telematics battery code on newer models. Honda: an EVAP purge code on the 2023–2024 CR-V hybrid. Acura: hybrid inverter codes on the 2013 ILX Hybrid and a telematics GPS code on the MDX, RLX and TLX. The CVT judder code P17F0 now also covers the 2013–2017 Pulsar (Sentra).

## 2.5.19 (27 November 2026)
- **More maker codes for Hyundai, Genesis and Kia.** 32 more manufacturer-specific codes, each explained only for the models, years and engines the maker's own service bulletin names. Hyundai: the 12-volt lithium battery code on the Elantra, Sonata and Tucson hybrids, the electric oil pump codes for the 8-speed dual-clutch gearbox (Santa Fe, Sonata and Santa Cruz 2.5 turbo, and the Elantra N, Kona N and Veloster N), the charging unit (ICCU) codes on the Ioniq 5 and Ioniq 6, and drive battery codes on the Kona Electric. Genesis: the charging unit code on the GV60. Kia: the 12-volt lithium battery code on the Niro and Sportage hybrids, charging unit codes on the EV6 and EV9, a battery heater relay code on the Niro EV, a CVT learning code on the Cerato, Soul and Seltos 2.0, an oil pump code for the Sorento and K5 2.5 turbo, and purge hose and generator belt codes on the Sorento hybrid.
- **More maker codes for Subaru.** 8 more Subaru codes, each explained only for the models and years Subaru's own service bulletins and technician newsletters name: a generator code on the 2014 XV (Crosstrek) hybrid, a blocked EVAP system code on petrol Imprezas, XVs (Crosstreks), Foresters, WRXs and Ascents, a direct-injection air-fuel imbalance code on the 2017–2019 BRZ, lost contact with the door mirror modules on the 2020 Liberty (Legacy) and Outback, a stuck passenger air mix door on the 2020–2021 Liberty (Legacy) and Outback, lost contact with EyeSight on the 2020 Impreza and Ascent, and a charging communication code on the Solterra.
- **Clearer Santa Fe hybrid purge hose code.** Hyundai's P1441 explanation no longer says which side of the purge valve the loose hose is on, because Hyundai's bulletin calls it the rear hose without saying which side that is.

## 2.5.18 (27 November 2026)
- **Android Auto help corrected.** The Help topic and the README said that turning on Android Auto's Unknown sources setting would make OBD2 Reader appear on the car's screen. It doesn't: Google leaves car apps like this one out of that setting, and Android Auto only lists them when they were installed from Google Play. The copy from GitHub therefore doesn't appear in Android Auto, on any phone or Android version. The help now says so, and that OBD2 Reader isn't on Google Play, so any app there with this name isn't ours. Everything else in the app works as before.

## 2.5.17 (23 November 2026)
- **More maker codes for Toyota, Lexus and Mazda.** 11 more manufacturer-specific codes, each explained only for the models, years and engines the maker's own service bulletin names. Toyota: hybrid codes for the Prius (poor engine power, engine doesn't start), the Camry and RAV4 hybrids (inverter over-current) and the RAV4 hybrid (high-voltage insulation near the rear motor), plus fuel pressure and fuel tank sensor codes for the RAV4 and Kluger. Lexus: pre-ignition on the IS 200t. Mazda: SKYACTIV automatic transmission fault, pre-ignition on the CX-9 turbo and the i-ELOOP capacitor.

## 2.5.16 (23 November 2026)
- **Safer with faulty adapters.** If an adapter sends far more than any real answer (more than 64 KB for one request) or won't stop sending, the app now stops reading it and treats it as a dropped connection, instead of using up the phone's memory.
- Behind the scenes: the automatic test that installs each release on four Android versions is steadier. It waits longer for slow emulators, tries again when the emulator's internet drops for a moment, and starts the app again if the first launch never appears.

## 2.5.15 (22 November 2026)
- Behind the scenes: the code for the app's main screen, which had grown to over 6,000 lines in one file, is now split into smaller files by feature (graphs, drive card, connecting, updates and so on). Nothing looks or works differently; this makes later changes easier and safer.

## 2.5.14 (21 November 2026)
- **Steadier readings on slow adapters.** When an adapter answers a request late, after the app has stopped waiting, that late answer is now set aside. Before, it could be taken for the answer to the next request, so a reading could briefly show the wrong value or the protocol search could miss the car.
- Behind the scenes: the way the app reconnects, waits out the ignition being off, and switches to one reading at a time for cars that need it is now checked by automatic tests on every change.

## 2.5.13 (21 November 2026)
- **Up-to-date building blocks.** The app is now built with the current Android build tools and Kotlin, and uses newer versions of the Android libraries behind its screens and buttons. Nothing should look or work differently; this keeps the app current and picks up the libraries' own fixes.

## 2.5.12 (20 November 2026)
- **Drive routes.** A wrong GPS position, like the far-away place a phone can report for a moment when GPS starts, is now left out. It no longer stretches the route on the drive card or the video overlay's map, or stops the trip summary from spotting that you drove the same route as last time.
- **Smoother sharing.** The drive card and the video overlay now read a long drive in the background, so the app doesn't pause while they open, and say so if a long drive takes a moment.

## 2.5.11 (19 November 2026)
- **Sheets you can read on Digital cockpit.** Sheets and menus took the style's see-through glass colour, so the page behind showed through their text. They're solid now.
- **Panels on Race telemetry.** The rows under Diagnostics and the tiles in sheets have a thin outline on Race telemetry, so they stand out from its near-black page instead of looking like text with no background.
- **The Dashboard graph keeps going.** Changing style, or a spell on another tab, no longer empties the Race telemetry graph, the Cyberpunk bars or each reading's little graph: they carry on with the last 30 seconds.
- **G-force starts sooner.** The g-meter learns how the phone sits in its mount from one gentle pull-away (to about 15 km/h, 10 mph), where it took about 45 km/h of speeding up and braking before, and remembers it for the next drive, so it shows straight away unless the phone sits another way. On Race telemetry its circle is as tall as the graph beside it and centred on it, with the reading underneath.
- **Buttons stay under the top strip.** Since 2.5.10 a strip covers the clock and icons when you scroll, but filled buttons such as Read codes and Record drive still slid over it. Now they go under it like everything else.
- **Sideways with the three navigation buttons.** On phones that put the back, home and recent buttons at the side when turned sideways, the page ran under them. It now stops beside them.

## 2.5.10 (16 November 2026)
- **Look.** Pages no longer slide under the clock and icons at the top of the screen when you scroll, and the status bar icons stay visible on the Pit lane and Kerb stripes. Red links and Delete buttons are easier to read on the darker styles, buttons on Race telemetry have dark text, and graph lines are easier to see on the light styles (Pit lane and Rally stage).
- **Deleting a recorded drive asks first.** Under Saved drives, Delete now asks before removing the drive, as everywhere else in the app.
- **Miles in Drive history.** Drive history and its totals use miles when you've chosen mph, like the rest of the app.
- **TalkBack.** The Reconnect automatically, Picture-in-picture and Alerts switches are read with their names and whether they're on, and the Cyberpunk and Race telemetry dials say miles an hour when you use mph.

## 2.5.9 (16 November 2026)
- **Tap to see your VIN.** With Hide VIN on, tapping the hidden VIN under Vehicle did nothing, so the only way to read it was to turn Hide VIN off. Now a tap shows the whole VIN on screen and another tap hides it again; it's hidden again by itself when you leave the app, before the recent-apps preview is taken. Reports, shared files and logs still follow Hide VIN.

## 2.5.7 (16 November 2026)
- **Hide VIN catches rare VINs too.** A VIN made only of numbers and the letters A to F looks like a sensor reading, so Hide VIN could miss it in the adapter log and in recordings. It's now caught by its check digit or by the "VIN" label beside it, and a module's VIN reply in the older KWP2000 format is hidden in the adapter log too.

## 2.5.6 (15 November 2026)
- **What your VIN says.** Under Your car, VIN details shows the model, trim, body, engine (size, cylinders, fuel, power and engine code), drive, transmission and where the car was built, from NHTSA's vPIC data (the US government's VIN database). The data is inside the app, so your VIN is read on your phone and never sent anywhere. It's most complete for cars sold in North America; anything it doesn't cover shows N/A. Your car shows the full name, such as 2021 Ford Explorer Platinum.
- **Choose your car from the VIN.** If no car is chosen yet, or the VIN says it's a different one, the app offers the car choice filled in from the VIN: model, year and, where it's certain, the engine. Nothing changes until you check it and tap Save.

## 2.5.5 (15 November 2026)
- **Look.** Sheets, dialogs and the bottom bar now use your style's own colours instead of a purple or pink tint, buttons follow your style's corner shape, and rows inside sheets stand out from the sheet behind them. Amber notes and scores are easier to read on the light styles (Pit lane and Rally stage).

## 2.5.4 (15 November 2026)
- **EV battery.** Under Diagnostics, for hybrids and electric cars: the high-voltage battery's charge, from the standard reading any make can report. Keep it open while the car charges to see how fast it's charging, about how many kW, and when it'll reach 80 % or full, with a graph of the charge. On the 2011–2017 Nissan Leaf and 2013–2019 Renault Zoe it also shows battery readings owners have found on their own cars, marked Unofficial. Cars without a high-voltage battery show N/A. Read-only, as always: the app never wakes, switches or commands the high-voltage system.
- **Trip summary.** The average speed can no longer show a little above the top speed after a very short drive that stops at once.

## 2.5.3 (14 November 2026)
- **Record and replay.** Under Car and connection: turn on Record car replies, and each time you connect, what your car answers to the app's requests is saved in a plain text file on your phone. Replay it later without the car, like the demo car, or share it with a bug report. Your VIN is left out unless Hide VIN shows it in full. The newest 10 recordings are kept.
- **G-force.** With your phone in a mount, its motion sensor shows forward and sideways g on the Dashboard and a g-meter on the Race telemetry layout. It learns how the phone sits in the mount after you drive off and brake once in a straight line; phones without a motion sensor show N/A. After a drive, the trip summary shows the peak braking, speeding up and cornering g and how many harsh moments there were (they don't change the driving scores), the drive card shows the peak g, recorded drives get g columns, and the video overlay shows a g-meter for drives recorded with it. It all stays on your phone.
- **Trip summary.** The Driving score figures are now centred in their boxes.

## 2.5.2 (14 November 2026)
- **Day and night styles.** Under Style, pick one style for the day and one for the night, and the app switches between them at sunrise and sunset, with the phone's dark mode, or with the light sensor. Sunrise and sunset are worked out on your phone; your location is never saved or sent. The switch fades over, and waits if you're touching the screen. Android Auto follows the car's own day and night with the same two styles.
- **Back up and restore.** Under Diagnostics, save your settings, trip and code history, performance times and recorded drives to one file wherever you choose, and restore it on a new phone. Routes and your VIN are left out unless you tick them. Restoring shows what's in the file first, and only takes back what this app made: anything else in the file is refused.
- **Custom readings** now refuse airbag module addresses, like the rest of the app.

## 2.5.1 (13 November 2026)
- **Hide VIN, on by default.** Your VIN is now hidden on screen, in code reports, shared files and the adapter log. Under Car and connection you can show it in full, or hide just the last six characters (the car's serial number).
- **Code history.** Under Deeper checks: every trouble code your car has shown, with when it first and last appeared and when it went away. It's kept on your phone only, per car, and you can clear it. It's in the code report too.
- **Permanent codes.** On cars that report them, the codes that stay until the car itself confirms the fault is fixed, even after clearing. Shown with your other codes.
- **What your car reports, grouped.** The list is sorted by part of the car, each reading shows its value now, and the ones your car doesn't report are folded away at the bottom.

## 2.5.0 (12 November 2026)
- **One-time reinstall needed.** This version has a new signing key, so it can't install over 2.4.4 or older. Uninstall the old app, then install this one from github.com/CalmAussie/obd2-reader/releases/latest. Settings and trips start fresh; saved videos, pictures and Downloads files stay.
- **More readings, for cars that report them.** Fuel trims, oxygen sensors (voltage and wide-range), fuel and fuel rail pressure, EGR, catalyst and exhaust gas temperatures, fuel rate, ethanol, driver demand and actual torque, evaporative system pressure, module voltage, run time and more. The app asks only for the ones your car says it has, and they don't slow the Dashboard down. Fuel trims and oxygen sensors say in plain words what they tell you, and the fuel trims show whether the engine is using its oxygen sensors right now. You can also put them in a Dashboard readout.
- **Graphs sorted into tabs.** All shows the graphs you've chosen, with a × to remove one and Add a graph to pick from everything your car reports, grouped by part of the car with each value now. Engine, Fuel, Air, Exhaust and Electrical show just their own readings to tap on or off. Up to six graphs at once (it was four).
- **Codes recently cleared?** A used-car check under Deeper checks: how far the car has gone, how many times it has warmed up and how long the engine has run since its trouble codes were last cleared, with the time and distance driven with the check-engine light on and the readiness monitors. Very small numbers can mean a fault was cleared to hide it before a sale. Anything your car doesn't report shows N/A, and the result is in the code report too.

## 2.4.4 (12 November 2026)
- **30 more maker-specific codes, for Volkswagen and Holden.** Volkswagen gains 29: the glow plug pressure sensor codes on the 2009–2014 2.0 TDI Jetta, Golf, Passat and Beetle, "cylinder switched off after misfires" and "fuel level too low" on 2008–2017 petrol models, three fuel and fuel vapour codes on the 2020–2022 Jetta and Taos, and eight charging codes on the 2023 ID.4. Holden gets its first: P1101 on the 2018–2020 Equinox 1.5 turbo. As before, each one is explained only for the models, years and engines the maker's own bulletin names, and [Which codes are covered](https://github.com/CalmAussie/obd2-reader/blob/main/docs/CODE-SUPPORT.md) lists them with their sources.
- **Car list.** Adds the Volkswagen ID.4 and Taos, and the Jetta's 1.4 turbo now runs to 2021.

## 2.4.3 (12 November 2026)
- **A notification when a new version is out.** About once a day, even when the app isn't open, it checks GitHub for a new version and, if there is one, shows a quiet notification with what's new. Tap it to open the Update window; nothing downloads until you tap Update. Each version is announced once, and not again if you tapped Later on it. It never checks while connected to your car, and you can turn it off under your phone's notification settings for OBD2 Reader (New versions).

## 2.4.2 (11 November 2026)
- **Maker-specific codes explained for your car.** About 180 codes that only mean something on certain makes now get the full explanation (what it means, what you might notice, common causes and what to check) when your chosen car is one the maker's own documents name. They cover 24 makes, including Toyota, Kia, Hyundai, Chrysler, Dodge, Jeep, Ram, Porsche, Subaru, Nissan, Mitsubishi, Honda, GM and more, and come from the makers' service bulletins and GM's engine diagnostic files. Choose your model and engine for the best match; codes your car isn't covered for still show what kind of fault they are. [Which codes are covered](https://github.com/CalmAussie/obd2-reader/blob/main/docs/CODE-SUPPORT.md) lists every one with its source, now with a section for each manufacturer.
- **Airbag modules are left alone everywhere.** Codes from other modules, Search every address and Module information no longer ask airbag modules on any make, as the J1850, second-network and Volvo searches already didn't. Reading codes can't set an airbag off, but the app now keeps its promise never to talk to them.

## 2.4.1 (11 November 2026)
- **Alerts is now under Deeper checks**, instead of on its own below Display and readings.
- The settings and checks inside each Diagnostics section are in alphabetical order, with Your car kept first in Car and connection.

## 2.4.0 (11 November 2026)
- **A tidier Diagnostics tab.** Settings and checks are grouped into sections that open and close: Car and connection, Deeper checks, Display and readings, and Help and feedback. Each shows what's inside, and remembers whether you left it open. Alerts stays on its own, and your trouble codes, vehicle and battery check are still at the top.
- Car and connection starts open until you've chosen your car.

## 2.3.1 (11 November 2026)
- **Swipe down to close settings.** Units, Dashboard readouts, Widget readings, Android Auto readings, Where your car was sold and Protocol now open as sheets you can swipe down to close, like the rest of Diagnostics. When one opens another, each swipe closes one, so two swipes take you back to Diagnostics.

## 2.3.0 (11 November 2026)
- **Module codes on older Fords and Mazdas.** Codes from other modules now works on 1996–2007 Fords and Mazdas that use J1850 PWM, such as the Tribute, Escape, Explorer and Ranger. It reads the ABS, instrument cluster and body modules straight away, and Search every address finds the rest. Many cheap clone adapters can't use J1850 PWM; a genuine ELM327 or OBDLink can.
- **The second network.** On Fords and Mazdas, Search the second network reads the modules on pins 3 and 11 (cluster, body, climate, audio and doors) with adapters that can switch to it, such as OBDLink MX+ and EX. Other adapters are told plainly that they can't.
- **1996–2000 Volvos.** On the 850, S70, V70, C70 and XC70, Codes from other modules reads Volvo's own modules with its keyword D3 B0 protocol: engine, ABS, automatic transmission, instrument cluster, immobiliser, climate, alarm, power seats and auxiliary heater, with Volvo's code numbers (such as CI-221) and what they mean.
- **True mileage on those Volvos.** Enhanced diagnostics shows the mileage stored in the instrument cluster, which stays right even when the dashboard odometer has stopped.
- The new searches leave airbag modules alone, and all of them only read.

## 2.2.0 (10 November 2026)
- **Boost pressure.** A new reading for turbocharged and supercharged cars: how far the manifold pressure is above the outside air. You can put it in a main readout, the Live data list, Graphs, the widget, Android Auto and recorded drives. Below zero is the engine's vacuum. It needs a car that reports manifold pressure; if the car doesn't report the outside air pressure, sea level is used and the reading is marked "est.".
- **Pressure units.** Choose kPa, psi or bar under Diagnostics → Units, for boost and manifold pressure.
- **Choose what Android Auto shows.** Diagnostics → Android Auto readings picks the four tiles next to speed and engine speed, from any of the app's readings. Changes show on the car's screen straight away.
- **Hyundai, Kia and cars from around the world.** The car list adds Hyundai, Kia and Genesis, plus SsangYong, Daewoo, Proton, Perodua, Tata, Mahindra, Maruti Suzuki, BYD, GWM, Haval, Chery, Geely, LDV, Lada and Datsun, and popular models from South-East Asia, India and Latin America for makes already listed. Each comes with its engines and redlines.
- **Not just Australia.** Notes about when OBD2 became required now follow where your car was sold: the US, Europe, Australia, New Zealand, Japan, China, India or elsewhere. The app works it out from your phone's region, and you can change it under Diagnostics → Where your car was sold.
- Units start the way your country uses them (mph and °F in the US, mph in the UK) until you choose.
- The demo car is now turbocharged, so boost has something to show.

## 2.1.0 (10 November 2026)
- **Older cars, back to 1994.** The car list now covers the first OBD2 cars: earlier years for over 200 models, earlier engines with their redlines, and models that ended in the 1990s, such as the Volvo 850, 940 and 960, Saab 900, Ford Taurus and Mazda RX-7.
- If your car uses an older system that an OBD2 adapter can't read, the app now tells you when you choose it. This covers cars from before 1996 in the US, Commodores before the VX, and EF and EL Falcons.
- The first OBD2 cars report fewer readings, and the car's "what may not work" list now says so.

## 2.0.1 (10 November 2026)
- **Speeds of 100 and over fit every style.** Retro digital always shows three digit cells, like a real digital dash, and Hairline's big speed shrinks a little to stay clear of the dial's numbers. Every style, Android Auto, the widget and picture-in-picture were checked at 188 km/h.
- **Recorded routes start in the right place.** When you started recording, the phone could hand over an old position it remembered from earlier (even somewhere else), which then began the route there. Only fresh positions are used now.
- **Android Auto shows the app's current icon.** If it still shows an old one, restart your phone: Android Auto keeps its own copy of app icons until then.

## 2.0.0 (6 November 2026)
- **OBD2 Reader 2.0.** The first version shared publicly. It's a free, read-only app for cheap ELM327 adapters: live engine data, trouble codes explained in plain English, driving scores, drive recording and video overlays, a home-screen widget, picture-in-picture and Android Auto, in 13 styles.
- Nothing new to learn if you're updating: your car, style, drives and settings carry over as they are.

## 1.27.2 (3 November 2026)
- **Retro digital now uses real LCD-style numbers.** The speed, engine speed and your three readings are drawn as seven-segment digits over their unlit "8"s, like an old digital dash.
- When there's no reading (before you connect, say), Retro digital lights the middle segment of each digit, so the dashes line up with the unlit digits behind them.

## 1.27.1 (3 November 2026)
- **OBD2 Reader is now open source** under the MIT licence: you're free to use, change and share the code. The README has been rewritten to be shorter and up to date, with fresh screenshots.

## 1.27.0 (3 November 2026)
- **Report a problem or suggest an improvement from the app.** Two new rows under **Diagnostics → Help** open a short form on GitHub, with your app version and phone already filled in (and, for a problem, your car and adapter's name). Nothing is sent until you submit the form yourself, and your VIN, location and adapter log are never added to it.

## 1.26.0 (3 November 2026)
- **Three new layouts**, from the palette button on the Dashboard. **Retro digital:** an 80s digital dash in glowing teal. A stepped bar-graph rev counter climbs through amber to red at your redline, the speed glows in big digits over their unlit "88", engine speed shows in amber beside it, and your three readings have segment bars.
- **Rally stage:** paper white, black and safety orange, like a rally co-driver's board. Engine speed is huge on a black board with hazard stripes and a rev bar with your redline marked, speed sits in a black frame, your first reading on an orange block and the other two in a strip below. Easy to read in sun.
- **Hairline:** fine lines on black, like a watch face. A hairline rev dial (a tick every 500 rpm, numbers every 1,000, red from your redline) with one orange needle wraps a big, thin speed, and your readings sit below as a quiet list.
- Each new layout carries through the app: the live-data list, buttons, Diagnostics, the style picker, drive cards and the Android Auto screen. Rally stage is a light style, so like Pit lane it's drawn in darker colours on the car's screen at night.

## 1.25.0 (3 November 2026)
- **New codes while you drive.** The app now checks the car's trouble codes every 30 seconds while connected (instead of every 2 minutes), including pending codes the car hasn't confirmed yet. When a new one appears mid-drive, it tells you with a quiet notification: no sound, vibration or pop-up, on the phone or in Android Auto, just a note in your notifications with what the code means. Tap it to open Diagnostics. Codes already there when you connect don't notify. You can change how these look in Android's settings under the "New trouble codes" notifications; the hot-engine and battery alerts still sound as before.

## 1.24.3 (2 November 2026)
- In the picture-in-picture window, the two smaller readings and their names are now centred in their halves of the window, like the big reading above them.

## 1.24.2 (2 November 2026)
- On Race telemetry, the Android Auto screen's shift lights now run the full width of the screen, across the top row of tiles: five green over speed, five amber over engine speed and five red over coolant. Android Auto doesn't let an app draw one strip across its grid, so the lights are split across the three tiles in line.

## 1.24.1 (2 November 2026)
- On the Android Auto screen, engine speed (the rev roundel on the liveries) now sits top centre in every style, with speed to its left.

## 1.24.0 (2 November 2026)
- **Same route as last time.** When you record a drive with its route and you've recorded the same journey before (same start, same finish, same roads, the same way round), the drive's summary compares the two: time, average speed, idling and top speed, each marked better or worse, plus your drive score when both recordings covered the whole drive. The two routes are read from their own recordings, the only place your location is ever kept, and nothing new is saved.
- **Android Auto in your style's layout.** The car screen's tiles are now drawn with the phone's own dashboard pieces in the style you've chosen: the race-number roundel and angled decals on the liveries, shift lights and data-logger rows with live traces on Race telemetry, the glowing speed ring and glass rows on Digital cockpit, and the neon heads-up display and chips on Cyberpunk. Trouble codes show on your style's plates too. Android Auto still sets the background, the grid and the names under each tile. Pit lane is drawn in darker colours while the car's screen is in night mode.

## 1.23.0 (1 November 2026)
- **Picture-in-picture, if you want it.** Once switched on, while you're connected (to your car or the demo), leaving the app keeps your readings in a small floating window over your other apps, like a video: your widget readings, the first one big, in your style's colours, lighting up near your redline or top speed just like the widget. Drag it anywhere, pinch to resize it, tap it for a Disconnect button or to go back to the full app. It's off to start with: turn it on with the **Picture-in-picture** switch under Reconnect automatically. Putting the window away keeps you connected (the notification still has Disconnect).

## 1.22.1 (1 November 2026)
- The widget's numbers now roll smoothly up and down while you're connected, instead of jumping every few seconds: they move a couple of times a second, easing towards each new reading from the car. To save battery they pause while your phone's screen is off.

## 1.22.0 (27 October 2026)
- **Choose the widget's readings.** **Diagnostics → Widget readings** picks up to three live readings for the home-screen widget, in order, from RPM, speed, the Dashboard's readings and the battery. The first is the one the 2 × 1 widget shows; with fewer than three, the others close up. RPM is shown in thousands with one decimal (700 rpm is 0.7k, 3,200 rpm is 3.2k). While the car isn't connected the widget still shows the last battery reading, code check and drive.

- **Upright widget sizes.** As well as 2 × 1, 4 × 1, 2 × 2 and 4 × 2, the widget now resizes to 1 × 2 (the first reading), 1 × 4 (your readings one under another) and 2 × 4 (your readings stacked with their notes, the status and the button). The one-column sizes open the app when tapped.
- **The widget lights up near the limit.** While connected, the RPM reading's cell takes your style's second colour in the last 10% before your engine's redline, and the speed reading's cell within 10% of your car's top speed. Top speeds are approximate published figures for each model and engine (from autoevolution.com's specs), covering about two thirds of the engines in the car list; with no engine chosen, the fastest version of your model is used, and a car with no published figure doesn't light up for speed.

## 1.21.1 (27 October 2026)
- Fixed: at 4 × 1 the widget could squeeze its 4 × 2 layout into one row, so the readings were cut off. On Android 12 and newer your launcher now picks the layout for the widget's actual size, so 4 × 1 shows the three readings in a row with the button at the end.
- The widget follows your phone's light and dark mode: with a light style (Pit lane) it's dark while the phone is in dark mode, keeping the style's accent, and it switches as the phone does.

## 1.21.0 (27 October 2026)
- **The widget comes in four sizes.** Resize it on your home screen to 4 × 2 (all three readings with their notes, and the button), 4 × 1 (the three readings in a row with the button), 2 × 2 (the three readings one per line, with the button) or 2 × 1 (the main reading, which is speed while connected and the battery otherwise, with the status). It changes layout to suit as you resize it.
- **The rev dial fits your engine.** The dial now ends just above your engine's redline, rounded up to the next thousand, instead of at 8,000 for almost every car: 7,000 for a 6,500 rpm engine like the Mazda Tribute's 2.3, 10,000 for an S2000 or RX-8, 4,000 for a big diesel. An engine typed by hand is matched by its size ("2.3" is the 2.3 I4), and with no engine chosen the dial uses the highest redline of that model's engines that year. The same scale is used on every style, in Android Auto, on drive cards and on video overlays. Diagnostics → Your car says which redline is being used.
- Fixed: the widget's background was white on some phones (including Samsung's One UI), so its light text was hard to read. It now takes your style's colours as intended, dark for the dark styles.
- Fixed: the small icon in the status bar and on notifications was still the old gauge. It's now the Spark plug from the app icon, on every notification: the connection, driving alerts and app updates.

## 1.20.1 (27 October 2026)
- The widget's three readings are now centred in their columns, label, value and note alike.

## 1.20.0 (27 October 2026)
- **A home-screen widget.** Touch and hold an empty spot on your home screen, tap **Widgets**, then **OBD2 Reader**. While connected it shows your speed, coolant temperature and battery voltage live. With the ignition off or the app not connected, it shows the last battery reading, the last trouble-code check and your last drive (distance and drive score), each with how long ago. Its button connects to your last adapter or disconnects; tapping anywhere else opens the app. It's drawn in your chosen style's colours with your app icon, it's 4 × 2 and can be resized, and anything not known yet says N/A. Demo car readings aren't kept for it.

## 1.19.0 (27 October 2026)
- **Choose the app icon's colour.** **Diagnostics → App icon** offers the Spark icon in eight colourways: Racing green (the default), App orange, Racing red, Hi-vis yellow, Cobalt, Graphite, Electric and Clean white. Each is shown as it looks on the home screen; tap one and your home screen and app list switch to it, usually within a few seconds. On Android 13 and newer with themed icons on, the icon still takes your home screen's colours.

## 1.18.3 (27 October 2026)
- On the Dashboard, under the driving score, **Performance timers**, **Last drive summary** and **Drive history** are now three buttons side by side instead of a list of links, shaped like the Connect and Demo car buttons in each style (angled on the liveries, square on Race telemetry, rounded on Digital cockpit, raked on Cyberpunk). The last two show once you've had a drive, and the row shares its width between the ones showing.

## 1.18.2 (27 October 2026)
- While connected to your car (or connecting), the **Demo car** button is hidden and **Disconnect** stretches across the whole row, in every style and sideways. It comes back when you disconnect.

## 1.18.1 (27 October 2026)
- Fixed: the spark plug on the app icon sat a little up and to the right of the middle. It's now centred on the green, across and down.

## 1.18.0 (26 October 2026)
- **British racing, a new style.** Cream and gold on British racing green, like a classic sports racer: cream and gold livery stripes, a cream race-number roundel and a gold rev ring. It's under the palette icon on the Dashboard, and carries into Android Auto in gold.
- **A new app icon: Spark.** A spark plug at an angle, cream on British racing green. On Android 13 and newer with themed icons turned on, it takes your home screen's colours like other apps.

## 1.17.0 (26 October 2026)
- **Enhanced diagnostics.** A new row under **Diagnostics** for readings your car's maker added beyond standard OBD2, read live while it's open. For Ford (and the Ford-built Mazda Tribute and later BT-50): transmission fluid temperature, gear, oil life, fuel pump and turbo wastegate duty, and the odometer, 12 V battery charge and battery temperature from the body module. For Toyota and Lexus: odometer, engine oil temperature and litres of fuel in the tank. For Subaru: transmission fluid temperature and airflow. For the Nissan Leaf (2011–2017): battery charge, capacity, voltage and temperature, and the 12 V battery. For the Renault Zoe (2013–2019): battery charge, health and temperature, range and odometer. For Opel and Vauxhall: oil life. Only the readings your car answers are shown. They come from owners testing them on their own cars rather than from the makers, and the app says so.
- **Module information**, for every make: each module's part number, supplier, hardware and software versions, serial number and the VIN it holds, from the standard identifiers modules use. A module holding a different VIN from the car's is pointed out, which can show a module that came from another car or wasn't programmed when it was fitted.
- Like the other checks, all of this only reads.

## 1.16.0 (26 October 2026)
Four deeper checks under **Diagnostics**. Like everything else in the app they only read: nothing is cleared or changed in the car, and the app blocks any command that isn't a read.
- **Readiness monitors.** The engine computer's own emission checks (catalyst, oxygen sensors, evaporative system, misfire and more) and whether each has finished since the codes were last cleared or the battery was disconnected. Emissions inspections usually want them complete. It also shows the check-engine light, the number of stored codes and the engine computer's software version (calibration ID).
- **Self-test results.** The measurements the engine computer took the last time it ran each check, such as oxygen sensor switching and catalyst efficiency, with the limits each must stay within, marked ✓ or ✗. A result near its limit can show a part wearing before it sets a code. On CAN cars.
- **Codes from other modules.** Asks the modules beyond the engine for their codes, at the addresses each maker uses: the ABS or stability control, airbags, power steering, instrument cluster, climate control, cruise radar and lane-keeping camera, as far as that make has them (for example Ford and Mazda's body, parking sensor and all-wheel-drive modules too; Honda's modules on their own 29-bit addresses; GM's transmission on its own address). Every make gets the engine and transmission computers. Each module shows its codes (stored or pending, with titles where known), "No codes", or that it didn't answer. **Search every address** then asks every address a module could use, about a minute, for modules the app doesn't know your make has; they're listed by their address. On CAN cars.
- **Custom readings.** Add a reading the app doesn't list by its request (service 01, 21 or 22), an optional module address, a formula using the reply bytes A, B, C… (for example `(A*256+B)/4`) and a unit. Readings are kept on your phone; touch and hold one to delete it.

## 1.15.0 (26 October 2026)
- **Battery readings with the ignition off.** When the car is switched off but the adapter is still connected, the app now shows the battery's voltage and roughly how charged it is (for example "12.5 V, about 80% charged"), on the Dashboard and in the battery reading. It comes from the adapter's own reading at the OBD2 port, so it doesn't need to wake the car.
- **Overnight battery watch.** Turn on **Diagnostics → Battery check → Watch the battery while the car is off**, leave the phone connected overnight (on charge, in range of the adapter), and the app notes the battery's voltage every 5 minutes. In the morning it says whether the battery held its charge or dropped faster than it should, which points to something draining it while the car is off. With it on, the app waits up to 24 hours for the car instead of 30 minutes.
- **Lets the car sleep.** While the ignition is off, the app now asks the car whether it's awake every 5 seconds instead of every 1.5, so it doesn't keep the car's computers from going to sleep. It still notices straight away when you turn the key, because the battery voltage changes as the car switches on.

- **A clearer message for adapters that only work with their maker's app.** An adapter that connects but never answers like an ELM327 (for example a ThinkDiag, Launch X431 or EasyDiag, which often show up under a serial number) now gets a plain explanation that it's locked to its maker's app, and what to try if it is an ELM327, instead of "No reply to 'ATZ'". Launch adapters are now recognised by name too.

## 1.14.0 (26 October 2026)
- **Drive history.** Every drive is now kept, not just the last one. **Drive history** (on the Dashboard, under the driving score) lists each drive with its date, distance, time and drive score, shows how your drive score has gone over your last 20 drives, and adds up the distance and time. Tap a drive for its summary and to share its card; tap and hold to delete it. Only the summary is kept (times, distances and scores), never your location.
- **Freeze frame.** When a trouble code is stored, the car keeps a snapshot of the engine at that moment. The app now reads it and shows it on that code's card, under **When it was set (freeze frame)**: engine speed, road speed, coolant, load, fuel trims, manifold pressure, intake air, throttle, airflow and how the fuel system was running, as far as your car records them. It's in the code report too, for your mechanic.
- **Battery check at start-up.** Connect with the ignition on and the engine off, then start the engine: the app measures the battery's resting voltage and how far it dips while the starter turns the engine, and rates it (a healthy battery stays above about 10 V). **Diagnostics → Battery check** shows the latest result and the ones before, so a battery that's getting weaker shows up before it lets you down. The demo car now starts the same way: a few seconds with the engine off, then a start (its checks are shown but not kept).
- **Route mini-map on the video overlay.** Overlay videos of drives recorded with their route now show the route's outline above the 30-second trace, shaded by speed like the drive card, with a dot that moves along it as the video plays.

## 1.13.9 (26 October 2026)
- **Put the graphs in your order.** On **Graphs**, tap and hold a graph and drag it up or down, or use **Change graph order** to move each one with ▲ and ▼. The order is kept, and a reading you turn on goes to the bottom.
- **Speed on the route outline.** The outline on drive cards is now shaded by how fast you drove each part: brighter where you were faster, dimmer where you were slower, all in the card's own colour and never fading to black.

## 1.13.8 (23 October 2026)
- Fixed: a drive that ended by switching the car off, without tapping **Disconnect**, never ended in the app. Many cars keep the OBD2 port powered with the ignition off, so the app just waited for the car to start again: the trip summary didn't come up, and **Last drive summary** still showed the drive before, so its drive card had no route outline from the drive you'd just recorded. A drive now ends once the ignition has been off for 3 minutes (a shorter stop carries on as the same drive), and its summary comes up.
- **Fewer gaps in the route.** On Android 12 and newer, recordings use the phone's fused location, which adds the phone's motion sensors to GPS, so short dropouts are bridged. Positions still come only from your phone's own location service and are only saved in the drive you record.
- **Route outline at the start and end of a drive without GPS.** When a drive starts or ends with no GPS fix (an underground car park, or a tunnel at the very end), the outline on the drive card is carried on by how far the car's speed readings say it went, in the direction it was heading. In the middle of a drive, a tunnel is still drawn as a straight line between where GPS was lost and found again: without maps, the app can't know the road's curves. The drive's CSV file is unchanged: rows without a fix stay blank.
- Fixed: a drive that ended while the app was in the background or closed could be lost. It's now kept on the phone the moment it ends, and its summary comes up the next time you open the app.

## 1.13.7 (23 October 2026)
- **Enter your VIN from the plate.** Some cars send a VIN that isn't quite theirs: the VIN stored in the engine computer can have a typo from when it was programmed, or belong to another car if the computer was replaced. **Diagnostics → Not your VIN? Enter it** lets you type the VIN from your VIN plate. It's kept on this phone only and used for the make and year and in reports instead. When the car's VIN is different, Diagnostics shows what the engine computer reports underneath, and reports list both, so a mechanic sees both too. Choosing a different car stops using the VIN you entered.
- Fixed: VINs from cars built outside North America, including many built in China for other markets, were wrongly called "may be misread" because their check digit didn't add up. Only North American VINs must use a check digit, so only those are checked now.

## 1.13.6 (23 October 2026)
- Fixed: after disconnecting and closing the app from Recents, the connection notification could stay behind, and tapping its **Disconnect** button didn't take it away. The notification now goes as soon as there's nothing connected (and no route being recorded), and **Disconnect** on a leftover notification clears it.

## 1.13.5 (23 October 2026)
- **Swipe between tabs.** Swipe sideways across the screen to move to the next tab (right to left) or back to the previous one (left to right): Dashboard, Graphs, Diagnostics. Taps, scrolling up and down, and short sideways nudges work as before.

## 1.13.4 (22 October 2026)
- **The phone doesn't lock while the app is open,** whether or not you're connected or recording. Minimise it and your phone locks as normal.
- **Minimised, it keeps going.** With the app in the background (Home, or Back from the Dashboard), the connection stays up and a drive you're recording keeps recording, as before. Back from the Dashboard now minimises the app on every Android version, instead of closing it on Android 10 and 11.
- **Record drive is on the Dashboard now,** under the Connect button, and only appears once you're connected to the car (it stays while a drive is recording, so you can stop it). Recorded drives are still under **Graphs → Saved drives**, where you can share them or make a video overlay even when you're not connected.
- **Closed, it stops.** Swipe the app away from Recents and it finishes and saves any recording, disconnects from the car and stops running in the background. If Android Auto is showing the app on the car screen, the connection carries on for the car screen.
- **The clock matches the app name.** It's now in the same font, size and colour as "OBD2 Reader" and sits on the same line, so it changes with your style.
- **Save or share the code report and adapter log.** **Save or share code report** and the adapter log's **Save or share** now ask whether to save the file to your phone (Downloads › OBD2 Reader) or share it as before. On Android 9 and older you pick the folder.
- Fixed: the VIN could come out wrong. When two of the car's modules answered at once, or an older car sent the VIN's parts out of order, the parts were joined together and showed as a different car's VIN. The app now keeps each module's answer separate, puts the parts back in order, and checks the VIN's check digit. If a VIN still fails the check, Diagnostics says it may be misread and the make and year aren't taken from it.

## 1.13.3 (22 October 2026)
- **A clock on the Dashboard,** just left of the style button. It follows your phone's 12 or 24-hour setting.
- Fixed: the protocol was worded differently on the Dashboard ("CAN 11-bit, 500 kbaud") and the Diagnostics tab ("ISO 15765-4 CAN (11-bit, 500 kbaud)"), so the same protocol looked like two different ones. Both now use the full standard name. The **Protocol** setting on Diagnostics also says which protocol Automatic found while you're connected, for example "Automatic · ISO 15765-4 CAN (11-bit, 500 kbaud)", instead of just "Automatic".

## 1.13.2 (22 October 2026)
- Fixed: tapping **Update** downloaded the new version, but Android's **Install** prompt sometimes never appeared, so nothing was installed. The app now shows the prompt from its own screen; if you've switched away, a notification appears, and tapping it opens the prompt.
- If an update can't install, the app now says why in a message that stays on screen, with Android's own reason (for example, Google Play Protect blocking it, or a download that didn't finish) and a button to get the new version from the release page instead. Before, it only showed a brief message that was easy to miss.
- **Samsung phones:** Samsung's Auto Blocker stops apps installing their own updates, usually without any message. The update offer now says to turn Auto Blocker off first (Settings › Security and privacy › Auto Blocker), and if the phone doesn't respond after the download, the app says so and points to Auto Blocker.
- The download's progress bar now moves smoothly to the end instead of stalling partway, and the download is faster.
- After an update installs, Android closes the app to replace it. A notification now says it's updated, and tapping it opens the app again.

## 1.13.1 (22 October 2026)
- **Your location, spelled out.** A new **Help → Your location** topic, the **Save the route too?** question and the README now say plainly that your location is never sent to the developer or anyone else: it's only stored on your phone, in the CSV file of a drive you record with its route, and only used to draw that route's outline on your share card.
- **Share preview in the same window.** **Share as a picture** now shows the card straight away, with **Story (9:16)** and **Square (1:1)** buttons to switch between the two shapes, and **Share** and **Cancel** underneath. No second window.
- **What's new since your version.** **Diagnostics → App updates** now has a **Check for updates** button. Tap the rest of the row to see the changelog for just the versions released after the one you have, with a button to get the newest. If you're up to date, it shows what's in your version.
- **Tap and hold to see the card big.** Hold the preview and it grows smoothly out of its place to fill the screen; let go and it shrinks back.
- The post's text is now just your score and #OBD2Reader, for example "My drive: 67/100 drive score. #OBD2Reader".
- Fixed: checking for updates could fail on a busy shared network (work, a café or a hotspot), because GitHub limits how often one internet address can ask. The app now falls back to GitHub's release page when that happens.
- Fixed: on the Digital cockpit style, the **Connect** button stayed dark and faded after you disconnected (it looked stuck pressed) until the app was fully closed and reopened. It now goes straight back to its bright blue-to-teal look.
- Fixed: on the Digital cockpit style, the small level bars under the readouts were so faint they were nearly invisible. They now show at full strength, as does the Digital cockpit preview in the Style picker.

## 1.13.0 (22 October 2026)
- **Updates from inside the app.** Once a day the app checks GitHub for a newer release, and **Diagnostics → App updates** checks straight away. When there's a new version, it shows what's new with **Update** and **Later**. **Update** downloads it with a progress bar and hands it to Android, which asks you to tap **Install**. On Android 12 and newer, later updates may install without asking once the app has installed its own update. Your settings, drives and recordings are kept.
- The first time, Android asks you to allow OBD2 Reader to install apps; the app takes you to that switch.
- The daily check never interrupts while you're connected to the car, and **Later** stops it asking again about that version. Only the version check and the download go to GitHub.

## 1.12.0 (22 October 2026)
- **Preview before you share a drive.** After you pick Story or Square, the card is shown as it'll look, with a **Share** button and **Cancel**. Nothing is saved or sent until you tap **Share**.
- **One score on each drive card.** Shared from **Race telemetry**, the card shows only your Racing score. From any other layout, it shows your **drive score**: the average of your Everyday and Efficiency scores, with those two shown underneath on the Story card. If a drive was too short for one of them, the drive score uses the other.
- **Score and route side by side.** On both the Story and Square cards, the score and the route's outline now sit on one row at the same height. On the Square card the stats move underneath.

## 1.11.1 (22 October 2026)
- **Code support table.** [docs/CODE-SUPPORT.md](docs/CODE-SUPPORT.md) lists every make and model in the car list, whether the generic codes apply, and how many manufacturer-specific codes are explained for each model year. It's built from the app's own car list and code library, and a test fails if it falls out of date.

## 1.11.0 (22 October 2026)
- **The full standard code list.** About 2,860 generic trouble codes are now explained, up from about 370: nearly every standard P0, P2 and U0 code, the P34 cylinder-deactivation codes and the U3 codes. Each has its standard name and an explanation for its kind of part, with how urgent it is, common causes and what to check. New kinds include hybrid and electric drive systems (with a warning about orange high-voltage parts), cylinder deactivation and variable valve lift, glow plugs, exhaust temperature and pressure, coolant pumps and level, engine oil level and condition, cruise control, power steering, and transmission switches and actuators.
- Every name was checked against more than one copy of the standard list, and a code was only added when they agreed on its name, letters, numbers and bank. The few they disagree on are left out and still say which system they belong to.
- **Ford's own definitions for some Ford and Lincoln codes.** Where Ford's published OBD documents define a Ford-specific code and say which model years it covers, the app uses Ford's definition for those years: P1336, P1450, P144A, P144C, P164A, P164B, P1646 and P1647, on 2018 to 2025 petrol models depending on the code. Choose your car (or connect so the VIN can be read) for these to show. On other years and other makes, these codes still say where to look them up, because they can mean something different there.

## 1.10.0 (22 October 2026)
- **Drive cards in your layout's style.** The shareable picture now looks like the Dashboard layout you share it from: livery stripes and a score ring on the liveries; shift lights lit by your score, a data-logger readout and channel-coloured panels on Race telemetry; a soft blue glow, a fine glowing ring and glass panels on the Digital cockpit; neon haze, scanlines, a segmented neon ring and split-colour digits on Cyberpunk.
- **Your route in recorded drives.** When you tap **Record drive**, the app asks whether to save the route too. If you say yes, each row of the drive's CSV gets **Latitude**, **Longitude** and **Location accuracy (m)** columns, so mapping software (Google My Maps, QGIS, Excel's map charts and the like) can draw where you were for every reading. The route keeps recording with the screen off. Rows with no recent GPS fix are left blank rather than repeating an old position.
- **Route outline on drive cards.** A drive that was recorded with its route gets its outline on the shareable picture: a line on the card's own background, with a ring where you started and a dot where you finished. No map, street names or coordinates are drawn.
- **Location stays in the recording.** Your location is only used while a drive is recording with the route, is written only into that drive's file on your phone, and is never kept anywhere else (not in trip summaries, alerts, settings or backups). Delete the drive and the route goes with it. Shared drive cards carry only the outline's shape.

## 1.9.2 (22 October 2026)
- **ThinkCar ThinkDiag and other maker-locked adapters.** ThinkDiag adapters are made for ThinkCar's own app. If one answers like a standard ELM327, it connects like any other adapter. If it doesn't, the app now says so plainly (it's a ThinkDiag, made for ThinkCar's app, and any ELM327-compatible adapter works), instead of "Couldn't connect" and retrying. BlueDriver adapters get the same message. A car with the ignition off is never blamed on the adapter: the message only shows when the adapter itself never answered like an ELM327.

## 1.9.1 (21 October 2026)
- **Engines for every model in the car list.** Choose your car now lists engines for all 640 petrol, diesel and hybrid models in the catalogue (up from 121), from 2000 to 2026: each with the years it was offered, its approximate redline for the rev dial, and whether it's diesel or hybrid (which changes the "may not work on your car" list). Models that already had engines gained ones that were missing, such as the 2000–2004 HiLux, the 2020-on Accord and S-Class, and the Cayenne Turbo models. Engines vary by country, so if yours isn't listed you can still type it.
- Fully electric models (Tesla, Leaf, Polestar 2 and others) say "Electric: there's no engine to choose" instead of asking you to type one.
- **Throttle on the Race telemetry trace.** The 30-second trace now shows throttle (green, 0–100%) along with engine speed and road speed, with a key under it. If a car doesn't report throttle, the line has a gap rather than dropping to zero. Standard OBD2 has no brake reading, so brake isn't shown.
- Fixed: in **Choose your car** (and **Diagnostics → Your car**), the **Engine** box worked like a plain text box. The list of engines only opened on a second tap, and only showed engines matching what was already typed. It's now a dropdown with an arrow, like Manufacturer and Year: one tap lists every engine offered for that model and year. You can still type an engine that isn't listed.

## 1.9.0 (21 October 2026)
- **Battery charging status.** Beside the battery voltage, the app now says whether the battery looks like it's charging: charging, charging weakly, not charging or overcharging with the engine running, and engine off (or engine off, low) when it isn't. It's on every style's battery readout, the live-data list and the Android Auto battery tile.
- It's an estimate, marked **(est.)**: standard OBD2 has no battery-current (amps) reading, so it's worked out from the voltage and engine speed, with the same limits as the battery alerts. It waits a few seconds before changing (20 seconds for "not charging"), so a moment's dip doesn't flip it. Cars with smart charging lower the voltage while cruising, which shows as "charging weakly". **Diagnostics → Help → Battery status** explains the limits.
- **Scan what your car reports** has a new **Battery** section: battery voltage (every car), whether the car offers the standard hybrid or electric battery data (shown raw, so it can be decoded for your car), and the hybrid battery's remaining life where reported. A 12-volt battery-current reading isn't part of standard OBD2, and the scan says so.

## 1.8.1 (21 October 2026)
- **More trouble codes explained.** About 370 generic trouble codes now have their standard name and a full explanation, up from about 150: what the code means, how urgent it is, common causes, what you might notice and what to check first. The new ones cover sensor faults (circuit low, high, range and intermittent), injectors, ignition coils and misfires for up to 12 cylinders, oxygen sensors and their heaters, fuel trim and pressure, EGR, EVAP, the electronic throttle, the transmission's sensors, gears and solenoids, diesel particulate filters, and lost communication between the car's computers.
- New help topic, **What codes it reads**: the app reads codes from the engine computer (and, on many cars, the automatic transmission), not from systems such as ABS, airbags or body electrics. Codes outside its list are named by system, and manufacturer-specific codes say where to look them up for your make.
- The README no longer says every generic code is explained in full.

## 1.8.0 (21 October 2026)
- **Trip summary.** When a drive ends (you disconnect or turn the ignition off), a summary comes up: distance, time driving and idling, average and top speed, best 0–100 km/h and the score in all three styles. **Last drive summary**, under the driving score, opens it again later.
- **Driving alerts.** A sound, vibration and notification (also shown on the Android Auto screen) when the engine runs hot, the oil gets too hot, the battery isn't charging or is overcharging, the battery is low with the engine off, or a new trouble code appears. Trouble codes are now checked every two minutes while connected. Turn alerts off under **Diagnostics → Alerts**.
- **Video overlay.** Make an MP4 of a recorded drive, with the shift lights, rev arc, speed, top speed, throttle and a 30-second trace, to lay over your dash-cam or phone footage in a video editor. Choose 1080p or 720p, on a green-screen or black background your editor can remove. Saved to Movies › OBD2 Reader (Android 10 and newer) and ready to share.
- **Shareable drive cards.** Turn a drive into a picture in your style: a 9:16 card for Shorts, TikTok and Reels or a square one for Instagram, with the score, distance, time, top and average speed. Saved to Pictures and ready to share.
- **Performance timers.** 0–100 km/h, 80–120 km/h and the quarter mile (0–60 and 50–70 mph in imperial), timed from the car's speed, with a start-light countdown, trap speed and your best times. The quarter mile is worked out from speed, so it's marked as an estimate.
- **Choose your readouts.** Pick which readings fill the Dashboard's main readouts (two on the liveries and Race telemetry, three on the Digital cockpit and Cyberpunk) under **Diagnostics → Dashboard readouts**.
- **Wider car coverage.** When a car leaves out a reading, the app uses a close standard one where there is one (accelerator pedal position for throttle, or the car's other coolant sensor) and labels it for what it is. **Diagnostics → Scan what your car reports** lists every standard reading your car reports and, for Ford-built cars, tries a few known Ford readings. Share the scan to help add readings for your car. Like everything else, the scan only reads.
- **Metric or imperial.** Choose km/h or mph and °C or °F separately under **Diagnostics → Units**. The Dashboard, Graphs, Android Auto, trip summaries, drive cards, video overlays and timers all follow it.
- **N/A instead of guesses.** A reading your car doesn't report, or stops answering, now says **N/A** everywhere it's shown, on the phone and in Android Auto, instead of a dash or the last number it had. One missed reply is common, so a reading only switches to N/A after three in a row.
- Everything above works the same for every car; nothing is tied to one make or model except the Ford readings tried in the car scan.

## 1.7.7 (20 October 2026)
- **Top speed this drive.** The highest speed since you connected now shows beside the speed in every style: in the corner of the speed panel on the liveries, under km/h on Race telemetry and the Digital cockpit, and beside KM/H on Cyberpunk. It's on the Android Auto speed tile and in the driving score card too.
- A speed only counts once two readings in a row reach it, so a single glitched reading can't set a top speed you never drove. It resets when you connect again; turning the ignition off and on mid-drive doesn't reset it.

## 1.7.6 (20 October 2026)
- Fixed: in **Choose your car**, the Engine box was squashed (thinner than the other boxes, with the text pressed against its edge). It's now the same size and style as Manufacturer, Year and Model.

## 1.7.5 (20 October 2026)
- Landscape keeps the app name at the top left in every style, with the livery stripes behind it across the full width of the screen. The dashboard sits underneath in two columns.
- Landscape on **Race telemetry**: the 30-second trace now sits beside the engine-speed and speed numbers, the same height as them, and coolant, fuel and Disconnect share one line underneath.
- The tab bar at the bottom is thinner in every style, upright and sideways.

## 1.7.4 (20 October 2026)
- Fixed: **Throttle** showed about 12–20% with your foot off the pedal, for example stopped at a red light. That's the raw throttle sensor, which almost no car reads as 0% when closed. The app now learns your car's closed-throttle reading (the lowest it sees, remembered for your car between drives) and measures from there, so it reads 0% with your foot off and 100% wide open. The Dashboard, Graphs, Android Auto, recorded drives and the driving score all use the corrected value.
- The adapter log still shows what the car actually sent, now labelled **Throttle sensor**.

## 1.7.3 (20 October 2026)
- Landscape on **Race telemetry**, small phones: when there isn't room for the 30-second trace under the big numbers, it moves below both columns at full width instead of being cut off.

## 1.7.2 (20 October 2026)
- Fixed: on **Race telemetry**, the big engine-speed number could run into the speed number on smaller phones, with large text, or sideways. Both numbers now shrink just enough to fit their column, sized for the widest reading (8,888 rpm) so they don't change size as the revs change.
- Fixed: readouts meant to fit on one line were wrapping onto a second line and pushing everything below them down:
  - Telemetry's coolant and fuel boxes now stay on one line.
  - The Digital cockpit's glass panels put each number and its unit on the same line.
  - The status line under Connect is shorter ("ELM327 v1.5 · CAN 11-bit, 500 kbaud").
  - The driving-score buttons (Efficiency, Everyday, Racing) no longer get cut short.
- Landscape on Race telemetry: the 30-second trace shortens to fit, so the whole left column is on screen.

## 1.7.1 (20 October 2026)
- Landscape: the tab bar is slimmer sideways (icons only), and the main dial re-fits whenever the screen's height changes, so it's never cut off at the bottom.

## 1.7.0 (20 October 2026)
- **Landscape.** Turn your phone sideways and every Dashboard style switches to two columns:
  - **Livery styles:** the rev roundel on the left; speed, coolant and fuel on the right.
  - **Race telemetry:** shift lights, the big numbers and the 30-second trace on the left; coolant, fuel, Connect and status on the right.
  - **Digital cockpit:** the speed ring on the left; the glass panels on the right.
  - **Cyberpunk:** the neon display on the left; the coolant, fuel and battery readouts on the right.
- The main dial is sized to fit the screen's height, Connect and the status sit beside it, and the live-data list underneath goes into two columns. Livery stripes are slimmer sideways so the readouts sit higher. Turning back to portrait restores the usual layout, and live readings, recording and the connection carry on throughout.

## 1.6.3 (20 October 2026)
- After you choose your car, a popup lists what may not work with it and why, so a missing reading isn't a surprise. Each one is marked **Probably won't work**, **May not work** or **Works, but slower**. For example:
  - Fuel level on Ford-built cars from before about 2008, like the 2006 Mazda Tribute, which don't send it over OBD2.
  - Oil temperature on most cars before about 2010.
  - Manifold pressure or MAF airflow, since most engines have one sensor or the other.
  - Timing advance on diesels, and slower updates on cars that use the older pre-CAN protocols.
- It's based on what cars like yours usually report. When you connect, the app still asks your car and shows everything it does report.
- Open the list again any time with **What may not work with this car** under **Diagnostics → Your car**.

## 1.6.2 (20 October 2026)
- Better at finding which readings your car reports. When the car is first asked, several of its modules (engine, gearbox and so on) can answer, each with its own list. The app used to take only the first answer, and if that wasn't the engine it could miss readings such as fuel level. It now combines every module's answer.
- Any dashboard reading still missing from the car's list is tried once anyway, because some cars answer readings they don't list.
- If the car really doesn't report fuel level or coolant temperature, the big Dashboard readouts now say **n/a** instead of a dash that looks like it's still loading. Many older cars, especially Ford-built ones from before about 2008, don't send fuel level over OBD2 at all; the fuel gauge gets it from the instrument cluster instead.

## 1.6.1 (20 October 2026)
- Fixed: on the **Race telemetry** layout, the shift lights across the top stayed dark in normal driving. They only started at about a third of the redline (around 2,300 rpm on most petrol cars), so at idle and everyday revs nothing lit up. They now cover the whole rev range: one light at idle, climbing one light at a time as the revs rise, all 15 just below your car's redline, and flashing blue at the redline as before.

## 1.6.0 (20 October 2026)
- **Cyberpunk** is now a dashboard layout of its own, alongside Race telemetry and Digital cockpit, instead of a livery colourway. It's a neon heads-up display: a segmented rev bar that climbs from cyan to magenta and turns red past your car's redline, the speed in big digits split into magenta and cyan ghosts, a strip of bars showing the last 15 seconds of revs, and glowing cut-corner readouts for coolant, fuel and battery, all over faint scanlines on a magenta-hazed night-city black. The live-data list and panels pick up its neon edges too.
- If you already chose Cyberpunk, you'll see the new layout straight away.

## 1.5.0 (20 October 2026)
- New **Cyberpunk** style: neon magenta and cyan on a night-city black, with sharp raked edges, a wide upright display font, and a neon glow on the rev ring, its disc and the livery stripes. Android Auto picks up its magenta and cyan too. Choose it with the palette button on the Dashboard.

## 1.4.2 (20 October 2026)
- Fixed: on some phones the "First, choose your car" step could disappear if Android rebuilt the screen just after the app opened (for example after a system setting changed). It now comes back until you've chosen your car or tapped **Not listed**.

## 1.4.1 (20 October 2026)
- The demo car now reports a VIN for the car you chose, so its make and year match **Your car** on the Diagnostics tab. (It always said it was a 2012 Ford before.)
- With a real car, if the VIN's make or year doesn't match the car you chose, Diagnostics says so and offers **Set my car to** the VIN's make and year. Fault codes are explained for the car you choose, so it's worth keeping them in step.

## 1.4.0 (20 October 2026)

### Your car comes first
- The first time you open the app, it asks for your car (make, year, model and engine) before anything else. If you skip it, it asks again when you tap Connect. Choose **Not listed** if your car isn't there.
- Trouble codes are now explained for your car. Manufacturer-specific codes (P1, B1, C1, U1 and similar) mean different things on each brand, so they're named for your make, for example "Toyota-specific code", with where to look it up. If you haven't chosen a car, the make read from the VIN is used.
- Your car also sets the rev dial's redline and the protocol tried first, as before.

### Driving score
- A new **Driving score** card on the Dashboard rates the current drive out of 100, in the style you choose:
  - **Efficiency:** gentle acceleration, low revs, little idling, anticipating stops and moderate cruising speed.
  - **Everyday:** smooth acceleration, gentle braking and relaxed revs.
  - **Racing:** for track days. Using the top of the rev range at full throttle, committed acceleration, not hitting the limiter, not labouring the engine and keeping temperatures in check. Shows your best 0 to 100 km/h time for the drive.
- Each part of the score has a bar, and the card shows a tip for the part that would help most. The score appears after about half a minute of driving and starts again with each new connection.
- Scores are worked out on your phone and never saved.

### Telemetry is only saved when you choose
- Nothing about your drives is saved unless you tap **Record drive**. Live graphs and the driving score are kept in memory only, for the current drive.
- Recorded drives are now left out of phone and Google backups, and out of moving to a new phone, so they stay on the phone unless you share them.
- Reports and logs you share are temporary copies, deleted the next time the app opens.

## 1.3.3 (20 October 2026)
- One **Bluetooth** option instead of separate Bluetooth Classic and Bluetooth LE choices. It lists your paired adapters straight away, then adds nearby ones as it finds them, whichever kind of Bluetooth they use, by name only.
- Tapping an adapter connects the right way for its kind. A Classic adapter that isn't paired yet gets paired first: Android asks for the PIN (usually 1234 or 0000), then the app connects, so there's no need to visit Android's Bluetooth settings.
- The in-app Help and the README are updated to match.

## 1.3.2 (20 October 2026)
- Choosing an adapter now lists each device by name only, without its Bluetooth address. Devices with no name are left out, adapters that look like OBD2 adapters stay at the top, and two devices with the same name are numbered, for example "OBDII" and "OBDII (2)".

## 1.3.1 (20 October 2026)

### Android Auto
- The car screen is now smooth too. It refreshes about five times a second (Android Auto limits how often a car screen may redraw), and each number glides between refreshes instead of jumping once a second.
- Live numbers are now drawn big in the livery's display font, with a bar under each reading and the engine speed inside the rev roundel.
- Fixed: every update of the car screen used to count as a brand-new screen. Android Auto allows only five of those before it closes an app with an error, so the car screen could shut down after a few seconds of live data. It now keeps one screen for every state (not connected, connecting, live and ignition off) and only changes the numbers, which Android Auto treats as a free refresh. Connection problems show as a pop-up message instead.

## 1.3.0 (20 October 2026)

### Smoother Dashboard
- Every figure on the Dashboard now glides to each new reading instead of jumping: the rev roundel and its number, the speed, coolant and fuel decals, every row in the live-data list, the race-telemetry numbers and the digital cockpit's ring and glass panels. Digits roll and bars and rings sweep, frame by frame, like the Graphs tab.
- The Dashboard's moving readings (engine speed, road speed, throttle, engine load, manifold pressure and airflow) are now asked for together in one request every cycle while the Dashboard is open, so they update as often as the graphs do. Slower readings like coolant and fuel still update every second or so.
- The 30-second traces in Race telemetry still span 30 seconds, however fast readings arrive.
- Off screen, nothing animates, so this doesn't cost battery on other tabs or with the screen off.

## 1.2.9 (20 October 2026)
- More efficiency while connected: buttons and status text no longer redraw the whole screen on every reading when nothing about them has changed, and the Graphs reading rate only updates while Graphs is open. The app now sits idle between readings on every tab, which saves battery and keeps it responsive on older phones.

## 1.2.8 (20 October 2026)
- Smoother and lighter while connected: live readings only redraw the Dashboard while it's on screen. Before, every reading also relaid out the whole app behind the Graphs and Diagnostics tabs. The Dashboard catches up the moment you go back to it.
- The install test now clears the emulator's own "isn't responding" pop-ups before it starts.

## 1.2.7 (20 October 2026)
- Less battery use while connected: the rev roundel no longer animates while you're on the Graphs or Diagnostics tab. It was keeping the phone busy redrawing a dial nobody could see, which also made the app slow to respond to accessibility tools on Android 8 to 10.
- The install test now checks the Disconnect button and taps the tabs reliably while live data is moving.

## 1.2.6 (20 October 2026)

Found by the new install test, which runs the published APK on real Android system images.

### Fixed
- **The Connect button was missing on Android 9 and newer.** The Demo car button took the whole row, so the only way to connect was through Android Auto or the notification. Connect and Disconnect now show beside Demo car on every Android version.
- Page titles, the trouble-code banner, the VIN and the big telemetry numbers showed in the plain body font instead of the style's heading font (wide italic, condensed or light).
- The Graphs chip for engine load read "load". It now reads "Engine load".

### Changed
- The install test also fails if the Connect, Demo car or Disconnect button is missing or too small to tap.

## 1.2.5 (20 October 2026)
- The APK is now signed with every Android signature scheme (v1, v2 and v3), so any browser, file manager or installer app accepts it.
- Every release is now tested automatically: the published APK is downloaded, installed on fresh Android 8, 10, 13 and 15 emulators, opened, run with the demo car and checked for crashes.
- The README has a QR code that downloads the APK straight to your phone, and clearer install steps. All you need is the APK.

## 1.2.4 (19 October 2026)

### Changed
- OBD2 Reader is now read-only. The **Clear codes** button is gone, and the app can no longer clear trouble codes, turn off the check-engine light or reset emissions readiness.
- Every command is checked before it reaches the adapter. Only the adapter's own settings and OBD2 read requests (live data, freeze frame, stored, pending and permanent codes, test results and vehicle info) get through. Anything that could change the car is blocked and noted in the adapter log.
- The Help section explains that the app is read-only, and that a workshop scan tool can clear codes after a repair.

## 1.2.3 (19 October 2026)

Fixes from a full QA pass (Android Lint, compiler warnings, unit tests and a code review).

### Fixed
- After disconnecting, the dashboard kept showing the last readings as if they were live. The gauges now clear; trouble codes and the VIN stay until the next connection.
- Tapping Connect straight after Disconnect could let the old connection's clean-up overwrite the new one, showing "Not connected" while connected.
- Disconnect now stops a Bluetooth Classic or Wi-Fi connection that's still being set up, instead of waiting for it to time out.
- A failed Bluetooth Classic attempt is closed before the fallback is tried, which some phones need before they'll open a second link.
- With the adapter log open, every reading redrew the whole log, which could make the app stutter. It now refreshes four times a second, and only while it's open.
- Two drives recorded in the same minute overwrote each other. Saved drives also have readable names now, such as "19 Oct 2026, 10:37 pm".
- A drive that's still recording can no longer be deleted.
- The Record drive button stayed enabled after disconnecting.
- On Android Auto, a status change that arrived just after a refresh (such as "Ignition off") could be left undrawn.
- The VIN could be cut off on narrow phones or with large text. It now shrinks to fit.
- If Android refuses the background connection service, the app no longer risks closing.

### Changed
- When the app reconnects by itself on opening and can't find the car, it stops after 3 minutes instead of 30, so opening it at home doesn't leave it searching. Once it has reached the car, it still keeps trying for 30 minutes after the ignition goes off.
- Graphs use less battery: smoother drawing with no per-frame memory churn, and an idle Graphs tab no longer redraws 60 times a second.
- The Graphs tab now has the livery stripes like the other tabs.
- VINs from Hyundai, Kia, Genesis, SsangYong, BYD and GWM are now recognised.
- Android 13+ themed (monochrome) app icon, and the location permission request now meets Android's rules for older phones.

## 1.2.2 (19 October 2026)
- The adapter log is now readable: every exchange with the adapter gets a plain-English line underneath. For example, "> 010C  < 410C319E" now reads "Engine RPM: 3,176 rpm", and multi-reading replies list each reading.
- Setup steps, the protocol found, which readings the car supports, the VIN and errors such as NO DATA or UNABLE TO CONNECT are all explained.
- Each request and its reply now sit on one line, and the explanations stand out from the raw traffic.

## 1.2.1 (19 October 2026)
- The adapter log now shows each trouble code with its definition and urgency right under the car's raw reply, for example "P0420: Catalytic converter efficiency below threshold (bank 1). Check when convenient."
- The latest code read stays pinned at the top of the log, so live data doesn't push it out of view, and it's included when you share the log.

## 1.2.0 (19 October 2026)

### Trouble codes explained
- Each trouble code now opens into a full explanation: what it means, how urgent it is (Stop soon, Check soon or Check when convenient), what you might notice, common causes and what to check, in order.
- Detailed explanations for about 200 of the most common generic codes, including misfires, oxygen sensors, fuel trim, catalytic converter, EVAP, EGR, timing, sensors, transmission and network faults. Any other code still gets a description of the system it belongs to.
- **Share code report:** sends a text report of every code with its explanation, plus the car's VIN and make, to your mechanic, email or a forum.

### Automatic reconnect
- The app reconnects to your adapter by itself when you open it, when Android Auto starts, and when you turn the ignition back on. Most cars are back on live data within a second or two.
- Turning the ignition off no longer drops the connection: the app shows "Ignition off" and picks up again as soon as the car answers.
- It keeps trying for 30 minutes, then stops so it doesn't drain your battery. Turn it off under **Diagnostics → Reconnect automatically**.

### Graphs and drive logs
- A new **Graphs** tab with live, smooth-scrolling charts for up to four readings at once, showing the last 10, 30 or 60 seconds, with minimum and maximum. Pause to look at a moment closely.
- Faster live data: on most cars from 2008 on, the app asks for up to six readings at once and polls the readings you're graphing first, for several times more readings a second.
- **Record drive:** saves every reading five times a second to a CSV file for Excel, Google Sheets or a data-logging tool. Open **Saved drives** to share or delete them.
- The adapter log can now be shared as a text file for troubleshooting.

## 1.1.0 (19 October 2026)

### New look
- A full redesign in a track-day livery style: livery stripes, a race-number roundel showing live RPM inside a segmented rev ring, angled decals for speed, coolant and fuel, and a timing-tower list for every other reading.
- Five start lights come on one by one while the app finds your car's protocol, then go out when it connects, and the rev ring sweeps like a car's self-test.
- Six liveries to choose from: Asphalt, Endurance, Kerb, Pit lane (a light style for sunlight), Drift and Apex.
- Two more layouts:
  - **Race telemetry:** shift lights, big numbers and a live 30-second trace for every reading.
  - **Digital cockpit:** one big speed in a glowing ring, on layered glass.
- Diagnostics: a check-engine banner that turns amber when codes are stored, trouble codes on bold plates, and the VIN on a decal.
- A "Check engine" tag appears on the dashboard roundel when codes are stored.
- New typeface throughout: Archivo.

### Android Auto
- The car screen picks up your style's colour for its buttons and icons.
- Engine speed shows a small rev roundel, and trouble codes show on the same plates as the phone.

### Changed
- Styles from 1.0 move to the closest new one: Midnight and Racing become Asphalt, Daylight becomes Pit lane, and Retro LCD becomes Drift.
- Releases are now named by app version, for example "OBD2 Reader 1.1.0 (build 7)".

## 1.0.5 (19 October 2026)
- Releases are signed with a permanent key, so every later version installs over the one before and keeps your settings. If you installed 1.0.4, uninstall it once first.

## 1.0.4 (19 October 2026)
First release.
- Live data and trouble codes from ELM327 adapters over Bluetooth Classic, Bluetooth LE (including the Veepeak OBDCheck BLE+) and Wi-Fi.
- Automatic protocol search, with a protocol picker and a "Choose your car" search by make, year, model and engine for cars that won't connect on Automatic.
- 69 makes from 2000 on, with VIN decoding.
- Android Auto screens for live data and trouble codes.
- In-app help, including Android Auto setup.

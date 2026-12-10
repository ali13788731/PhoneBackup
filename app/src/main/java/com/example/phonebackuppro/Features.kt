package com.example.phonebackuppro

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.vector.ImageVector

/** FREE = everyone, PAID = Basic package (and Pro), PRO = Pro package only (Pro includes everything of Basic). */
enum class Tier { FREE, PAID, PRO }

/** READY = works in this build, LIMITED = works only partly / on some phones, SOON = possible but not built yet, IMPOSSIBLE = Android does not allow it. */
enum class Status(val label: String) { READY("آماده"), LIMITED("محدود"), SOON("به‌زودی"), IMPOSSIBLE("ناممکن") }

/** What tapping an unlocked feature does. */
enum class Act { NONE, SECTION, FILES, APPS, DEVICE, SETTINGS, CALENDAR, ACCOUNTS, DEDUP, AUTO, TRANSFER }

enum class Cat(val title: String, val icon: ImageVector) {
    COMM("مخاطبین و ارتباطات", Icons.Rounded.Contacts),
    MEDIA("عکس، فیلم و صدا", Icons.Rounded.Photo),
    DOCS("اسناد و فایل‌های شخصی", Icons.Rounded.Description),
    APPS("برنامه‌های نصب‌شده", Icons.Rounded.Android),
    MSG("پیام‌رسان‌ها", Icons.Rounded.Chat),
    SYS("تنظیمات سیستم", Icons.Rounded.Settings),
    WEB("مرورگر و اینترنت", Icons.Rounded.Language),
    ACC("حساب‌ها و تقویم", Icons.Rounded.CalendarMonth),
    HW("اطلاعات دستگاه", Icons.Rounded.Memory),
    SEC("امنیت و احراز هویت", Icons.Rounded.Key),
    DIRS("پوشه‌های مهم اندروید", Icons.Rounded.Folder),
    BK("قابلیت‌های پشتیبان‌گیری", Icons.Rounded.Backup),
    RS("قابلیت‌های بازیابی", Icons.Rounded.Restore)
}

/**
 * One line of the feature catalog. The last six fields answer, for every feature, the questions of the spec:
 * root? special permission? ADB? manufacturer API? Google Play limit? restorable on another phone?
 */
data class Feature(
    val id: String, val cat: Cat, val title: String, val sub: String,
    val tier: Tier, val status: Status, val act: Act = Act.NONE,
    val section: Section? = null, val kinds: Set<FileKind> = emptySet(), val hint: String = "",
    val perm: String = "", val adb: Boolean = false, val rootOnly: Boolean = false, val oem: Boolean = false,
    val play: String = "", val restore: String = "بله"
)

private val ALL_FILES = "دسترسی به همه‌ی فایل‌ها (Android 11+)"
private const val PLAY_ALL_FILES = "گوگل‌پلی «دسترسی به همه‌ی فایل‌ها» را فقط برای برنامه‌های پشتیبان‌گیری می‌پذیرد؛ در کافه‌بازار محدودیتی نیست"

private fun media(id: String, title: String, sub: String, kinds: Set<FileKind>, hint: String = "", status: Status = Status.READY, note: String = "") =
    Feature(
        id, Cat.MEDIA, title, sub, Tier.PRO, status, Act.FILES, kinds = kinds, hint = hint,
        perm = "اجازه‌ی رسانه + $ALL_FILES برای فایل‌های مخفی", play = PLAY_ALL_FILES,
        restore = if (note.isEmpty()) "بله؛ در مسیر اصلی (روی گوشی دیگر هم کار می‌کند)" else note
    )

object Catalog {
    private val P = Tier.PAID
    private val PR = Tier.PRO
    private val F = Tier.FREE

    val all: List<Feature> = listOf(
        // ---- 1. contacts & communication
        Feature("contacts", Cat.COMM, "مخاطبین (نام، شماره‌ها، ایمیل)", "پشتیبان و بازیابی کامل — رایگان", F, Status.READY, Act.SECTION, Section.CONTACTS,
            perm = "مخاطبین (خواندن/نوشتن)", restore = "بله؛ JSON یا VCF، روی هر گوشی"),
        Feature("contact-extra", Cat.COMM, "عکس، آدرس و گروه‌بندی مخاطبین", "عکس کوچک، آدرس پستی و گروه‌های شما در فایل پشتیبان و VCF ذخیره و بازیابی می‌شود", F, Status.READY, Act.SECTION, Section.CONTACTS,
            perm = "مخاطبین", restore = "بله؛ گروه‌ها با همان نام ساخته می‌شوند"),
        Feature("sms", Cat.COMM, "پیامک‌های دریافتی و ارسالی", "پشتیبان و بازیابی با ذخیره‌ی تاریخ و وضعیت خوانده‌شدن", P, Status.READY, Act.SECTION, Section.SMS,
            perm = "پیامک + موقتاً «برنامه‌ی پیش‌فرض پیامک» برای بازیابی", play = "گوگل‌پلی برای پیامک/تماس مجوز ویژه (Permissions Declaration) می‌خواهد", restore = "بله؛ با پیش‌فرض‌کردن موقت برنامه"),
        Feature("calls", Cat.COMM, "تاریخچه‌ی تماس‌ها (ورودی، خروجی، بی‌پاسخ، مدت، زمان)", "پشتیبان و بازیابی", P, Status.READY, Act.SECTION, Section.CALLS,
            perm = "گزارش تماس (خواندن/نوشتن)", play = "گوگل‌پلی مجوز ویژه می‌خواهد", restore = "بله؛ بعضی برندها نوشتن در گزارش تماس را محدود می‌کنند", oem = true),
        Feature("sms-draft", Cat.COMM, "پیامک‌های پیش‌نویس", "همراه پیامک‌ها ذخیره و بازیابی می‌شوند", P, Status.READY, Act.SECTION, Section.SMS, perm = "پیامک"),
        Feature("mms", Cat.COMM, "پیامک چندرسانه‌ای (MMS) و پیوست‌ها", "متن و پیوست‌ها در mms.json و پوشه‌ی mms-media ذخیره می‌شود؛ فقط خروجی است", PR, Status.LIMITED, Act.FILES,
            perm = "پیامک", restore = "خیر/محدود؛ اندروید اجازه‌ی نوشتن MMS را به‌سادگی نمی‌دهد"),
        Feature("sim", Cat.COMM, "مخاطبین سیم‌کارت", "در بعضی گوشی‌ها از همان فهرست مخاطبین خوانده می‌شود", P, Status.LIMITED, perm = "مخاطبین", oem = true),
        Feature("voicemail", Cat.COMM, "پست صوتی", "فقط وقتی اپراتور آن را در گوشی ذخیره کند", P, Status.IMPOSSIBLE, oem = true, restore = "خیر"),

        // ---- 2. media
        media("photos", "تمام عکس‌ها (دوربین، دانلود، اسکرین‌شات، ویرایش‌شده)", "جستجوی عمیق دانه‌به‌دانه؛ حتی پوشه‌های مخفی و فایل‌های بدون پسوند", setOf(FileKind.PHOTO)),
        media("videos", "تمام فیلم‌ها و ضبط صفحه", "همه‌ی ویدئوها در حافظه و کارت حافظه", setOf(FileKind.VIDEO)),
        media("audio", "فایل‌های صوتی، موسیقی و ضبط صدا", "شامل ضبط صدای محیط و ضبط مکالمه در صورتی که گوشی روی حافظه ذخیره کرده باشد", setOf(FileKind.AUDIO)),
        media("raw", "فایل‌های RAW دوربین", "DNG, CR2, NEF, ARW و مانند آن همراه عکس‌ها ذخیره می‌شوند", setOf(FileKind.PHOTO)),
        media("hidden", "تصاویر و ویدئوهای مخفی", "پوشه‌های نقطه‌دار و .nomedia؛ قفل گالری برندها (مثل پوشه‌ی امن) در دسترس برنامه‌ها نیست", setOf(FileKind.PHOTO, FileKind.VIDEO), status = Status.LIMITED),
        Feature("dedup", Cat.MEDIA, "تشخیص فایل‌های تکراری", "مقایسه‌ی دقیق محتوا (SHA-256) نه فقط نام؛ نمایش فضای قابل‌آزادسازی", PR, Status.READY, Act.DEDUP,
            perm = ALL_FILES, restore = "—"),

        // ---- 3. documents
        media("docs", "PDF، Word، Excel، PowerPoint، TXT", "همه‌ی اسناد در همه‌ی پوشه‌ها", setOf(FileKind.DOC)),
        media("archives", "ZIP، RAR و فایل‌های فشرده", "", setOf(FileKind.ARCHIVE)),
        media("apkfiles", "فایل‌های APK و XAPK", "APKهای دانلودشده در حافظه", setOf(FileKind.APK)),
        media("datafiles", "فایل‌های JSON، XML و دیتابیس", "فایل‌های داده‌ی قابل‌دسترسی در حافظه", setOf(FileKind.DATA)),
        media("everything", "همه‌ی فایل‌ها (حافظه‌ی داخلی و کارت حافظه)", "شامل Download، Documents، فایل‌های بدون پسوند و مخفی", FileKind.values().toSet()),

        // ---- 4. apps
        Feature("apps", Cat.APPS, "فهرست برنامه‌ها + فایل APK برنامه‌های کاربر", "نام، نسخه، نام بسته و فایل APK (شامل Split APK)", PR, Status.READY, Act.APPS,
            perm = "QUERY_ALL_PACKAGES", play = "گوگل‌پلی استفاده از QUERY_ALL_PACKAGES را محدود می‌کند", restore = "نسخه‌ی APK ذخیره می‌شود؛ نصب مجدد با نصب‌کننده‌ی سیستم (Split APK نیاز به نصب‌کننده‌ی ویژه دارد)"),
        Feature("app-data", Cat.APPS, "داده، تنظیمات و دیتابیس داخلی برنامه‌ها", "اندروید فایل‌های خصوصی هر برنامه را از بقیه جدا می‌کند", PR, Status.IMPOSSIBLE,
            adb = true, rootOnly = true, restore = "خیر بدون روت"),
        Feature("games", Cat.APPS, "فایل ذخیره‌ی بازی‌ها", "فقط ذخیره‌هایی که در حافظه‌ی عمومی یا Android/media هستند", PR, Status.LIMITED, Act.FILES, kinds = FileKind.values().toSet(), hint = "Android/media",
            perm = ALL_FILES, play = PLAY_ALL_FILES, restore = "بله برای ذخیره‌های حافظه‌ی عمومی؛ ذخیره‌ی ابری بازی‌ها جداست"),

        // ---- 5. messengers
        Feature("whatsapp", Cat.MSG, "رسانه‌ی واتساپ", "عکس، ویدئو، صدا و اسناد در پوشه‌ی واتساپ", PR, Status.READY, Act.FILES, kinds = FileKind.values().toSet(), hint = "WhatsApp",
            perm = ALL_FILES, play = PLAY_ALL_FILES),
        Feature("whatsapp-chat", Cat.MSG, "تاریخچه‌ی چت واتساپ", "فقط از راه پشتیبان رسمی خود واتساپ", PR, Status.IMPOSSIBLE, restore = "فقط با روش رسمی واتساپ"),
        Feature("telegram", Cat.MSG, "فایل‌های دانلودشده‌ی تلگرام", "پوشه‌ی Telegram و Android/media/org.telegram", PR, Status.READY, Act.FILES, kinds = FileKind.values().toSet(), hint = "Telegram",
            perm = ALL_FILES, play = PLAY_ALL_FILES),
        Feature("eitaa", Cat.MSG, "رسانه‌ی ایتا", "", PR, Status.READY, Act.FILES, kinds = FileKind.values().toSet(), hint = "Eitaa", perm = ALL_FILES),
        Feature("bale", Cat.MSG, "رسانه‌ی بله", "", PR, Status.READY, Act.FILES, kinds = FileKind.values().toSet(), hint = "Bale", perm = ALL_FILES),
        Feature("rubika", Cat.MSG, "رسانه‌ی روبیکا", "", PR, Status.READY, Act.FILES, kinds = FileKind.values().toSet(), hint = "Rubika", perm = ALL_FILES),
        Feature("soroush", Cat.MSG, "رسانه‌ی سروش", "", PR, Status.READY, Act.FILES, kinds = FileKind.values().toSet(), hint = "Soroush", perm = ALL_FILES),
        Feature("chat-db", Cat.MSG, "متن چت‌ها در بقیه‌ی پیام‌رسان‌ها", "متن چت‌ها داخل داده‌ی خصوصی هر برنامه است", PR, Status.IMPOSSIBLE, rootOnly = true, restore = "خیر"),

        // ---- 6. system settings
        Feature("settings", Cat.SYS, "تنظیمات سیستم قابل‌خواندن", "صدا، روشنایی، فونت، زبان، منطقه‌ی زمانی، زنگ‌ها و…", PR, Status.LIMITED, Act.SETTINGS,
            perm = "بدون مجوز ویژه (فقط خواندن)", oem = true, restore = "فقط خروجی؛ بازیابی تنظیمات از برنامه‌ی عادی مجاز نیست (WRITE_SETTINGS برای چند مورد)"),
        Feature("wifi", Cat.SYS, "شبکه‌های Wi-Fi ذخیره‌شده و رمزها", "از اندروید ۱۰ به بعد برای برنامه‌ها بسته است", PR, Status.IMPOSSIBLE, rootOnly = true, restore = "خیر"),
        Feature("vpn-dns", Cat.SYS, "تنظیمات VPN و DNS", "برنامه‌ی عادی نمی‌تواند پروفایل VPN را بخواند/بنویسد", PR, Status.IMPOSSIBLE, rootOnly = true),
        Feature("launcher", Cat.SYS, "چیدمان صفحه‌ی اصلی، آیکون‌ها و ویجت‌ها", "در اختیار لانچر هر برند است", PR, Status.IMPOSSIBLE, oem = true, restore = "خیر"),
        Feature("wallpaper", Cat.SYS, "تصویر پس‌زمینه", "برنامه‌ی عادی از اندروید ۱۱ به بعد دسترسی خواندن ندارد", PR, Status.LIMITED, oem = true),

        // ---- 7. browser
        Feature("bookmarks", Cat.WEB, "بوکمارک‌ها و تاریخچه‌ی مرورگر", "کروم و بقیه داده‌ی خود را برای برنامه‌ها باز نمی‌کنند؛ از خود مرورگر Export بگیرید", PR, Status.IMPOSSIBLE, restore = "خیر"),
        Feature("passwords", Cat.WEB, "رمزهای ذخیره‌شده، کوکی و نشست", "عمداً پشتیبانی نمی‌شود؛ مدیر رمز گوگل/مرورگر همگام‌سازی امن دارد", PR, Status.IMPOSSIBLE, restore = "خیر"),

        // ---- 8. accounts & calendar
        Feature("calendar", Cat.ACC, "تقویم‌ها و رویدادها", "خروجی و بازیابی: عنوان، زمان، مکان، تکرار؛ رویداد تکراری دوباره اضافه نمی‌شود", PR, Status.LIMITED, Act.CALENDAR,
            perm = "تقویم (خواندن)", restore = "فعلاً فقط خروجی JSON؛ بازیابی در نسخه‌ی بعد"),
        Feature("accounts", Cat.ACC, "حساب‌های متصل (گوگل و…) و داده‌ی همگام‌شده", "فهرست حساب‌ها با تعداد مخاطب/رویداد؛ رمز و توکن حساب خوانده نمی‌شود", PR, Status.LIMITED, Act.ACCOUNTS,
            perm = "مخاطبین و تقویم", restore = "خیر؛ با ورود به حساب، داده خودش همگام می‌شود"),
        Feature("notes", Cat.ACC, "یادداشت‌ها، یادآورها و وظایف", "هر برنامه جای مخصوص خودش دارد و API عمومی ندارد", PR, Status.IMPOSSIBLE, oem = true),
        Feature("mail", Cat.ACC, "ایمیل‌ها", "داده‌ی برنامه‌ی ایمیل خصوصی است", PR, Status.IMPOSSIBLE),

        // ---- 9. hardware
        Feature("device", Cat.HW, "مشخصات گوشی (مدل، اندروید، پردازنده، حافظه، باتری، حسگرها)", "گزارش JSON", PR, Status.READY, Act.DEVICE, restore = "فقط گزارش"),

        // ---- 10. security
        Feature("certs", Cat.SEC, "گواهی‌ها، کلیدهای خصوصی، SSH، توکن‌ها و اطلاعات بانکی", "عمداً پشتیبان‌گیری نمی‌شود؛ ذخیره‌ی بدون رمزنگاری قوی خطرناک است و اندروید هم اجازه نمی‌دهد", PR, Status.IMPOSSIBLE, restore = "خیر"),

        // ---- 11. folders
        Feature("dirs", Cat.DIRS, "DCIM, Pictures, Movies, Music, Download, Documents, Recordings, Ringtones…", "با گزینه‌ی «همه‌ی فایل‌ها» در بالا پوشش داده می‌شود", PR, Status.READY, Act.FILES, kinds = FileKind.values().toSet(),
            perm = ALL_FILES, play = PLAY_ALL_FILES),
        Feature("android-data", Cat.DIRS, "Android/data و Android/obb", "از اندروید ۱۱ برای برنامه‌ها بسته است (Android/media باز است)", PR, Status.IMPOSSIBLE, adb = true),

        // ---- 12. backup capabilities
        Feature("full", Cat.BK, "پشتیبان کامل", "مخاطبین + تماس + پیامک در یک فایل", P, Status.READY),
        Feature("selective", Cat.BK, "پشتیبان انتخابی", "انتخاب دقیق افراد/دسته‌ها", P, Status.READY),
        Feature("incremental", Cat.BK, "پشتیبان افزایشی", "فقط فایل‌های جدید/تغییرکرده کپی می‌شوند", PR, Status.READY, Act.FILES, kinds = FileKind.values().toSet()),
        Feature("auto", Cat.BK, "پشتیبان خودکار و زمان‌بندی", "روزانه یا هفتگی در پوشه‌ی انتخابی", PR, Status.READY, Act.AUTO),
        Feature("pause", Cat.BK, "توقف و ادامه، درصد پیشرفت", "با توقف، دفعه‌ی بعد از همان‌جا ادامه می‌دهد", PR, Status.READY, Act.FILES, kinds = FileKind.values().toSet()),
        Feature("verify", Cat.BK, "بررسی سلامت فایل پشتیبان", "اثر انگشت SHA-256 هر فایل هنگام کپی ثبت می‌شود و «بررسی سلامت» دوباره با آن مقایسه‌اش می‌کند", PR, Status.READY),
        Feature("targets", Cat.BK, "مقصد: حافظه، کارت حافظه، فلش USB، پوشه‌ی ابری", "هر پوشه‌ای که سیستم‌فایل اندروید نشان دهد", PR, Status.LIMITED, Act.FILES, kinds = FileKind.values().toSet(),
            restore = "بله؛ ابر فقط اگر برنامه‌ی ابری از نوشتن در پوشه پشتیبانی کند"),
        Feature("encrypt", Cat.BK, "رمزنگاری AES-256 و رمز فایل پشتیبان", "AES-256-GCM با رمز شما؛ کلید از رمز با PBKDF2 ساخته می‌شود. بدون رمز بازیابی ممکن نیست", F, Status.READY),
        Feature("compress", Cat.BK, "فشرده‌سازی", "", P, Status.SOON),
        Feature("phone2phone", Cat.BK, "انتقال مستقیم بین دو گوشی (Wi-Fi / هات‌اسپات)", "با QR و کد ۸ نویسه‌ای، رمزنگاری‌شده، بدون سرور؛ فقط مخاطبین، تماس‌ها و پیامک‌ها (مخاطبین رایگان است)", F, Status.READY, Act.TRANSFER,
            perm = "اینترنت (فقط برای اتصال محلی بین دو گوشی)", restore = "بله؛ در گوشی مقصد همان پنجره‌ی بازیابی باز می‌شود"),
        Feature("compare", Cat.BK, "مقایسه‌ی اطلاعات قبل و بعد از بازیابی", "بعد از بازیابی، تعداد قبل و بعد هر بخش را نشان می‌دهد", P, Status.READY),

        // ---- 13. restore capabilities
        Feature("r-contacts", Cat.RS, "بازیابی فقط مخاطبین", "بدون دست‌زدن به بقیه‌ی اطلاعات — رایگان", F, Status.READY, Act.SECTION, Section.CONTACTS),
        Feature("r-files", Cat.RS, "بازیابی عکس، فیلم و فایل‌ها", "هیچ فایل جدیدی بازنویسی نمی‌شود؛ فقط جاهای خالی پر می‌شود", PR, Status.READY, Act.FILES, kinds = FileKind.values().toSet(),
            perm = ALL_FILES, restore = "بله"),
        Feature("r-merge", Cat.RS, "ادغام به‌جای جایگزینی", "موارد تکراری وارد نمی‌شوند", P, Status.READY),
        Feature("r-old", Cat.RS, "بازیابی از نسخه‌های قدیمی", "فایل‌های پشتیبان با تاریخ ذخیره می‌شوند", P, Status.READY)
    )

    fun byCat(): List<Pair<Cat, List<Feature>>> = Cat.values().map { c -> c to all.filter { it.cat == c } }
}

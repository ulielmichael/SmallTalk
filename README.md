<div dir="rtl">

# SmallTalk

אפליקציית ווב להודעות בזמן אמת: צ'אטים פרטיים, קבוצות ושיתוף קבצים.
נבנתה עם Java 17, ‏Spring Boot, ‏Vaadin ו-MongoDB.

## התקנה והרצה

צריך להתקין: JDK 17 ומעלה, Maven, ו-Docker (או שרת MongoDB אחר).

</div>

```bash
git clone https://github.com/ulielmichael/SmallTalk.git
cd SmallTalk
docker compose up -d
mvn spring-boot:run
```

<div dir="rtl">

האתר נפתח בכתובת http://localhost:8080. יוצרים שני משתמשים ב-Signup, ונכנסים עם השני בחלון גלישה בסתר כדי לנסות צ'אט.

## הגדרות (משתני סביבה)

| משתנה | ברירת מחדל | תפקיד |
|---|---|---|
| `MONGODB_URI` | `mongodb://localhost:27017/smalltalk` | כתובת מסד הנתונים, למשל של MongoDB Atlas |
| `SMALLTALK_ENCRYPTION_KEY` | ריק | מפתח הצפנה: 32 בתים ב-Base64 (`openssl rand -base64 32`) |
| `SMALLTALK_KEY_FILE` | `~/.smalltalk/master.key` | הקובץ שבו נוצר מפתח אוטומטית, אם לא הוגדר מפתח |
| `PORT` | `8080` | הפורט של השרת |
| `LAUNCH_BROWSER` | `true` | פתיחת דפדפן בהרצה |

- אין לשמור סיסמאות בקובץ `application.properties`.
- חשוב לגבות את מפתח ההצפנה. בלעדיו אי אפשר לקרוא הודעות שמורות. שני מחשבים שמחוברים לאותו מסד נתונים חייבים להשתמש באותו מפתח.

## בדיקות ובנייה

</div>

```bash
mvn test                      # does not need MongoDB
mvn -Pproduction package      # creates target/smalltalk-0.0.1-SNAPSHOT.jar
java -jar target/smalltalk-0.0.1-SNAPSHOT.jar
```

<div dir="rtl">

## אבטחה: מה יש ומה עדיין אין

- תוכן הודעות, קבצים ושמות קבצים נשמרים מוצפנים ב-AES-256-GCM, עם מפתח נפרד לכל צ'אט. סיסמאות נשמרות כ-BCrypt.
- **זו עדיין אינה הצפנה מקצה לקצה.** ההצפנה מתבצעת בשרת, ולכן מי ששולט בשרת יכול לקרוא הודעות. המחלקות `ECDHService` ו-`DigitalSignatureService` קיימות בקוד אך אינן מחוברות לצ'אט.
- הודעות שנשמרו בגרסה הראשונה מוצגות כרגיל, אך נשארות לא מוצפנות במסד הנתונים.
- בסביבה אמיתית יש להריץ מאחורי HTTPS.

</div>

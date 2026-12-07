<div align="center">

# 📓 Зошит

**Паперовий блокнот у телефоні — з лініями, рукописними шрифтами, S-Pen і наліпками.**

![Android](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-1.9-7F52FF?logo=kotlin&logoColor=white)
![No internet](https://img.shields.io/badge/інтернет-не_потрібен-555)
![Size](https://img.shields.io/badge/APK-~600_KB-blue)

<img src="docs/screenshots/library.jpg" width="240" alt="Бібліотека зошитів">
&nbsp;
<img src="docs/screenshots/classic.jpg" width="240" alt="Сторінка зошита — Класика">
&nbsp;
<img src="docs/screenshots/neon.jpg" width="240" alt="Сторінка зошита — Неон">

</div>

---

## ✨ Що вміє

- **Текст лягає точно на лінії** — як у справжньому зошиті, при будь-якому розмірі шрифту й інтервалі.
- **4 рукописні шрифти** — Каліграфія, Рукопис, Недбалий, Шкільний.
- **Малювання стилусом** — ручка, каліграфічне перо, маркер і гумка з урахуванням натиску (S-Pen, кнопка-гумка).
- **Наліпки й фото** — рамки «Полароїд», «Скотч», «Голограма»; вставка картинок через «Поділитися» з будь-якого застосунку.
- **7 скінів** — Класика, Темна ніч, Крафт, Y2K Гламур, Креслення, Пергамент, Неон.
- **Обкладинки й папір** — 10 кольорів обкладинки, лінійка / клітинка / крапки / чистий аркуш.
- **Пароль на зошит** — AES-256-GCM + PBKDF2. Забув пароль — не відновить ніхто.
- **Експорт у PDF** — одним тапом у «Завантаження».
- **Зум і перегортання сторінок**, скасування/повтор дій.
- **Повністю офлайн** — жодних дозволів, реклами чи аналітики.

## 🎨 Скіни

<div align="center">
<img src="docs/screenshots/dark.jpg" width="180" alt="Темна ніч">
<img src="docs/screenshots/kraft.jpg" width="180" alt="Крафт">
<img src="docs/screenshots/blueprint.jpg" width="180" alt="Креслення">
</div>

## 🛠 Збірка

Потрібні JDK 17 та Android SDK (API 34).

```bash
./gradlew assembleDebug        # debug APK
./gradlew bundleRelease        # підписаний AAB для Google Play
./gradlew testDebugUnitTest    # тести (Robolectric)
```

Для релізного підпису поклади `keystore.properties` у корінь проекту або в `~/keys/zoshyt/`:

```properties
storeFile=/шлях/до/zoshyt-upload.jks
storePassword=...
keyAlias=upload
keyPassword=...
```

Ключі та `keystore.properties` у git не потрапляють (див. `.gitignore`).

## 📦 Про застосунок

| | |
|---|---|
| Пакет | `ua.khanter.zoshyt` |
| Мін. Android | 10 (API 29) |
| Мова інтерфейсу | українська |

[Політика конфіденційності](PRIVACY.md)

---

<div align="center">
Зроблено з ❤️ в Україні · © 2026 Artem Khanter
</div>

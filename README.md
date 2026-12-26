# EthanScanner

![EthanScanner: a crumpled bill is scanned, cleaned up and locked in a safe](docs/banner.png)

A free Android app that photographs papers, cleans them up, reads them and keeps them in an encrypted vault. Made for Indian hospital claims, invoices and expenses. No ads, no account, and no internet permission.

## See it work

<p align="center">
  <a href="https://github.com/user-attachments/assets/f8abfdea-dd99-497f-886a-8ed3e30b317f"><img src="docs/demo.gif" width="300" alt="Demo: a photo of a hospital bill is added, straightened, cleaned, read, put with its claim and made ready to send"></a>
</p>
<p align="center"><a href="https://github.com/user-attachments/assets/f8abfdea-dd99-497f-886a-8ed3e30b317f">Watch the video</a> (47 seconds, no sound). Recorded in the real app. All the papers are made-up samples.</p>

<table>
  <tr>
    <th width="33%">Finds the corners</th>
    <th width="33%">Straightens and cleans</th>
    <th width="33%">Reads the details</th>
  </tr>
  <tr>
    <td width="33%"><img src="docs/screens/corners.png" width="100%" alt="Crop screen with yellow squares on the four corners of a bill lying on a table"></td>
    <td width="33%"><img src="docs/screens/clean.png" width="100%" alt="The same bill, now straight, white and easy to read"></td>
    <td width="33%"><img src="docs/screens/details.png" width="100%" alt="Hospital name, kind of paper, date, total and bill number filled in from the photo"></td>
  </tr>
  <tr>
    <th width="33%">Tracks a claim</th>
    <th width="33%">Sends one PDF</th>
    <th width="33%">Adds up expenses</th>
  </tr>
  <tr>
    <td width="33%"><img src="docs/screens/claim.png" width="100%" alt="Claim screen with the total, days left and a checklist of missing papers"></td>
    <td width="33%"><img src="docs/screens/send.png" width="100%" alt="Choices for sending a claim: one indexed PDF or one per paper, and a size limit"></td>
    <td width="33%"><img src="docs/screens/expenses.png" width="100%" alt="Spending for the financial year, split by category"></td>
  </tr>
</table>

## Install

Needs Android 10 or newer.

1. On your phone, open the [latest release](../../releases/latest) and download the **arm64-v8a** APK. Only some older or low-cost phones need **armeabi-v7a** instead.
2. Open the file. Android asks once for permission to install apps from your browser.

To update, install the newer APK over the old one. **Do not uninstall the app first: that erases its vault.** Make a backup in Setup now and then.

## What it does

- **Scan**: camera with edge detection, gallery photos, PDFs, or files shared from WhatsApp and email.
- **Clean**: removes shadows and yellow light, levels tilted pages, strengthens faded thermal bills.
- **Read**: hospital or shop name, bill number, date, total, GSTIN (checksum verified) and CGST/SGST/IGST. English and Hindi.
- **Details from any paper**: ID cards, vehicle papers, policies, certificates, marksheets, bank papers, letters, tickets and more. Other papers keep any printed "Label: value" too. Every detail can be edited, added or removed, and all the text can be copied.
- **Folders**: keep papers together and send a whole folder in one tap, to [EthanShare](https://github.com/danyjoeisawesome-svg/ethanshare) or any other app, as one PDF per paper or a single PDF. Setup > Send everything packs the whole vault into one ZIP with its folders.
- **Long press** a paper, folder or claim to open or delete it. A paper's photo can be saved to the gallery first.
- **Claims**: one folder per hospital stay, a checklist of missing papers, warnings for duplicate or out-of-window bills, and one indexed PDF for the insurer. PDFs can be kept under 5 MB, 2 MB or 500 KB.
- **Expenses**: totals by financial year, month and category; PDF and CSV export, with a warning for bills scanned twice.
- **Vault**: AES-256 encryption, fingerprint or PIN lock, Aadhaar masking, password-protected backup.

## Good to know

- The app can misread, above all on blurred, cut-off or crumpled papers. Check amounts, dates and numbers against the paper before you use them.
- Copies you save to the phone or send to another app are not encrypted.
- The camera screen with edge detection is Google's and runs in Google Play services, under Google's terms. Without Play services, use gallery photos or PDFs.
- If the phone is lost or reset, a backup is the only way to get the papers back.

## Build

Needs JDK 17 or newer and the Android SDK (platform 36, build-tools 36.0.0).

```
gradlew.bat testDebugUnitTest      fast logic tests
gradlew.bat assembleRelease        APKs in app/build/outputs/apk/release
```

On-device tests are in `app/src/androidTest`. Debug builds are a separate app (`com.ethanscanner.app.debug`) with their own vault, so testing does not touch real papers.

To sign with your own key, create a `keystore.properties` file (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Without it, release builds are signed with your PC's debug key. An APK signed with a different key cannot update an installed copy.

## Layout

- `core/`: plain Kotlin rules (bill reading, claim checklist, photo cleanup, PDF writer)
- `data/`: vault, OCR, pictures, export
- `ui/`: screens, drawn like an old billing-counter computer: blue screen, square boxes, one terminal font
- `assets/ocr/`: the text recognition models

## Licence

[MIT](LICENSE). The bundled PaddleOCR models are Apache 2.0, the VT323 font is under the SIL Open Font License, and ONNX Runtime is MIT. See [NOTICE.txt](app/src/main/assets/ocr/NOTICE.txt).

The banner was made with Google Gemini.

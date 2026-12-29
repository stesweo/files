# Files

A keypad-friendly file manager for the Qin F21 Pro, in the same monochrome SF Pro style as the other
apps. Its tools follow [Prism File Explorer](https://github.com/techflyers/Prism-File-Explorer).

## Features

- Browse, search, copy, move, rename, delete (with a recycle bin), multi-select
- Open ZIP, 7z, RAR and TAR archives like folders, and open or extract single files, also from
  other apps such as the browser's downloads
- Make ZIPs (plain or AES password); extract ZIP, 7z, RAR, TAR, GZ, XZ, BZ2
- Terminal (Android's shell)
- PDF: rotate, delete, move, extract and merge pages, add text, watermark, page numbers, password,
  make smaller, pictures to PDF
- Pictures: turn, mirror, crop, draw, add text, colour and light, resize
- Sound and video: cut, join, take out or remove sound, turn, shrink, black and white, speed
- Viewers: text, pictures, PDF, music, video, Word, Excel, PowerPoint, OpenDocument, e-books,
  comics, Markdown, web pages, CSV, SQLite databases, fonts, and any file as bytes
- Text recognition (OCR) in pictures and PDF pages, Latin script
- Install split apps (.apks, .xapk, .apkm)
- Compare two folders
- "Save to Files" in other apps' share lists
- Duplicate finder, checksums, space by type and by folder, go to path

The app has no internet permission.

## Keys

OK opens, Left/Right switches tabs, * selects, Menu or holding # shows actions, Back goes up.

## Code from others

MuPDF (AGPL-3.0, `app/libs`), the Termux terminal (Apache-2.0, `com/termux` and `jni`), docx-preview
(Apache-2.0) and JSZip (MIT) in `assets/docx`, and 7-Zip 24.08 (LGPL with the unRAR restriction,
Prism's build, `app/src/main/jniLibs`) for RAR.

## License

GPL-3.0; MuPDF keeps its own AGPL-3.0.

# OfficeKu

OfficeKu is a fork of Libreon (GPL-3.0-or-later, see LICENSE), rebranded
with package `com.oryn.dokumenku`, an ML Kit document-scan module, and
outputs in `Download/OfficeKu`. Version 1.4.0 makes direct per-page PDF
text-object editing the main "Edit teks asli" path (selected glyphs are
removed from the content stream and the replacement drawn at the original
size/position/colour, any page count, no Draw import; Draw is demoted to a
backup because its import stops the engine process on the dense tagged
Rapor PDF even at 1-3 pages) and fixes replacement size following screen
zoom (see LAPORAN-EDIT-LANGSUNG.md). Version 1.3.0 tightens the Draw page range to
3 pages with a text-density check after a 10-page range still stopped the
engine, adds a lightweight PDFium "Ganti teks" replacement, and adds PDF
tools (page numbers, watermark text, extract text) with no paywall (see
LAPORAN-PDFSTUDIO.md). Version 1.2.1 guards that mode against many-page PDFs that stop the
engine on a phone (page-range editing, Indonesian crash screen with a
capped retry and clear exits) and replaces the upstream fox launcher icon
and in-app logo with an OfficeKu document/K icon (see
LAPORAN-FIX-RELOAD.md). Version 1.2.0 adds an "Edit teks asli" mode
that opens a PDF in the LibreOffice Draw engine so its original text can be
edited; it always saves a new copy to `Download/OfficeKu` and never
overwrites the original (see LAPORAN-EDIT-TEKS-ASLI.md).

The LibreOffice/Collabora engine binaries in `third_party/lok/` were taken
from the official Libreon 1.1.2 arm64-v8a release APK (SHA-256 verified
against the release SHA256SUMS) instead of being recompiled from engine
source. The corresponding application source is this tree; engine source is
LibreOffice/Collabora Online (MPL-2.0). PDFium is the pinned prebuilt
chromium/8100 build (see `scripts/fetch-pdfium.sh`).

Direct PDF text editing uses PdfBox-Android 2.0.27.0
(`com.tom-roush:pdfbox-android:2.0.27.0` from Maven Central), an
Apache-2.0 port of Apache PDFBox 2.0.27; AAR size 3,254,019 bytes
(SHA-256 30277f879cfd571db2a137582c95516a0d4ea6778e945519bc58ca93d57d88c7),
no permissions declared in its manifest. Apache License 2.0:
https://www.apache.org/licenses/LICENSE-2.0

This build is for Ziggy QC. It is signed with a provisional QC-only key
unless Ziggy/Oryn confirm it as the final key; the final keystore must be
the same for the local build and the CI path so overwrite installs keep
working.

# Search

## Overview

Locale-independent text normalization for comparing search strings without changing the labels shown to users. [SearchText.kt:searchKey]

## Interface

- [`searchKey(text: String): String`](./SearchText.kt) is module-internal and returns a normalized comparison key. Its private `isMark` helper identifies Unicode combining marks. [SearchText.kt:searchKey] [SearchText.kt:isMark]

## Invariants

- Empty input returns immediately. ASCII skips Unicode normalization; non-ASCII text is decomposed with NFKD before processing and recomposed with NFC afterward. [SearchText.kt:searchKey]
- Whitespace and Unicode space characters collapse to one ASCII space between retained content; leading and trailing spaces are omitted. Processing advances by Unicode code point. [SearchText.kt:searchKey]
- Case folding uses the locale-independent lowercase of uppercase. Combining marks following a Latin base and the diaeresis following Cyrillic `е` are removed; other marks are retained. [SearchText.kt:searchKey] [SearchText.kt:isMark]

## Side Effects

- None outside local string computation and allocation; the search functions do not access storage, network, or Android services. [SearchText.kt:searchKey] [SearchText.kt:isMark]

## Verification

- From the repository root, run: `./gradlew :app:testDebugUnitTest`

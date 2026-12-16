# webviewup-core

Vendored `core` module from [JonaNorman/WebViewUpgrade](https://github.com/JonaNorman/WebViewUpgrade) (`main` at commit `5a5a7d11b5e67bba37787a697f45c9f5d45e6dda`), licensed under the Apache License 2.0 (see `LICENSE`).

Vendored because Maven Central `io.github.jonanorman.android.webviewup:core:0.1.0` predates Android 14+ (API 34+) read-only DEX loading fixes, Android 15/16 `isInstalledPackage` hooks, and multi-process sandboxed WebView stub services.

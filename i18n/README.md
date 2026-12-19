# i18n

This module houses the string resources and translations for Verse.

Original English strings live in `src/commonMain/moko-resources/base/`.
Translations are maintained in this repository: each locale has its own
directory under `src/commonMain/moko-resources/` (for example `fr/`,
`ar/`, `es/`), and Verse ships 67 languages. There is no external
translation platform — to fix or add a translation, edit the locale's
`strings.xml` in place and open a pull request. New English strings
must be added to every locale in the same change; see
[CONTRIBUTING.md](../CONTRIBUTING.md) for the full contribution route.

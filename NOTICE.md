# Third-Party Notices & Dictionary Attribution

WordBar Android is licensed under the MIT License (code only).

## Inspiration
- Product concept inspired by [jonesli/desktop-word-helper](https://github.com/jonesli/desktop-word-helper) (MIT License) and the classic Windows floating vocabulary trainer《不知不觉背单词》.

## Dictionary Data Policy
- The default `tools/sample_dict.json` bundled in this repository (and rebuilt by the public release workflow) contains 50 basic open-domain English words authored for demonstration and testing purposes (MIT / CC0).
- Full exam dictionaries (CET4 / CET6 / KaoYan / TOEFL / TOEIC / IELTS / GRE, ~48,905 words) can be locally compiled for **personal study only** via `tools/build_dict_db.py` (from GitHub or a local desktop-word-helper `assets/dict` directory), referencing open data compiled by `jonesli/desktop-word-helper` (`kajweb/dict`, `kknono668/toeic-vocab-tw`, and `ECDICT`). The compiled full database is not covered by the code license; do not redistribute third-party dictionary datasets commercially without verifying respective dataset licenses.

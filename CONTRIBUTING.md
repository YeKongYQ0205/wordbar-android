# Contributing to WordBar Android

Thank you for your interest in contributing!

## Development Workflow

1. Fork and create a feature branch (`feat/...` or `fix/...`).
2. Follow TDD for core engine, repository, geometry, and parser changes:
   - Run Python tests: `python -m unittest tools/test_build_dict_db.py -v`
   - Run Android JVM unit tests: `./gradlew testDebugUnitTest`
   - Run Android Lint: `./gradlew lintDebug`
3. Do **not** commit third-party copyrighted dictionary databases (`word_catalog.db` in Git must remain built from `tools/sample_dict.json`).
4. Keep commits scoped, descriptive, and free of machine-specific paths (`local.properties` is git-ignored).

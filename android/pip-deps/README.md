# Chaquopy offline wheels

PyPI ships `pyaes` only as a source tarball. Chaquopy’s build pip often fails with `No matching distribution found for pyaes`.

These wheels are installed from `app/build.gradle.kts` in dependency order.

To refresh:

```text
py -3.13 -m pip download rsa pyasn1 -d android/pip-deps
py -3.13 -m pip download pyaes -d android/pip-deps
py -3.13 -m pip wheel android/pip-deps/pyaes-1.6.1.tar.gz -w android/pip-deps
py -3.13 -m pip download telethon==1.45.0 -d android/pip-deps --no-deps
```
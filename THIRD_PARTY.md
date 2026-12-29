# Parts from other projects

## Wireless flasher: MIT License

`tools/netodin_r930.py` is a changed copy of `installer/netodin.py` from
<https://github.com/Depth118/galaxy-watch-wearos>. `tools/netodin_fast.py` builds on it.

```
MIT License

Copyright (c) 2026 Safan Sulfikar

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Android Open Source Project: Apache License 2.0

<https://www.apache.org/licenses/LICENSE-2.0>

- `src/bt_offload/test/inc/android/*.h`: headers with their original notices
- `src/bridge/hub/odm/etc/permissions/android.hardware.context_hub.xml`

## Google's Material Symbols: Apache License 2.0

- `src/bezel_app/app/src/main/res/drawable/touch.xml`: the icon `touch_app` from <https://github.com/google/material-design-icons>

## Without a notice of ours

- `src/bridge/shim/stubs`: only names and signatures of Android's and Google's classes, needed to compile against them
- `targets/r930/patches/60-charging-screen/r930lpm.rc`: based on `init.sec-charger.rc` from Samsung's firmware

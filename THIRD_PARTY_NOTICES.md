# Third-Party Notices

OpenMaas is licensed under the Apache License, Version 2.0. This file lists
third-party components included in or distributed with OpenMaas together with
their license notices. These components remain under their own licenses and are
not relicensed under Apache-2.0.

## @phosphor-icons/vue

- Project: Phosphor Icons
- Package: `@phosphor-icons/vue` (used by `maas-web`)
- License: MIT

```text
MIT License

Copyright (c) 2020 Phosphor Icons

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

## Silo (pgsty/silo)

- Project: Silo — S3-compatible object storage, community-maintained fork of MinIO by PGSTY
- Component: `pgsty/silo` container image, standard multi-arch image
- Default pinned tag: `pgsty/silo:RELEASE.2026-12-16T00-00-00Z`
- Multi-arch index digest: `sha256:e4c99e238f95c277084ff4ea3d1767cda5cd53739d1405d86f5bb6cfa5022d8f`
- License: GNU Affero General Public License v3.0 or later (AGPL-3.0-or-later)
- Copyright: MinIO, Inc.; modifications Copyright PGSTY
- Source: https://github.com/pgsty/silo
- License text: https://github.com/pgsty/silo/blob/main/LICENSE

The Silo image is pulled/operated as a separate container and is not relicensed
under Apache-2.0. When distributing a bundled image or a modified Silo build,
include the upstream license and notices and provide the corresponding source
as required by AGPL-3.0-or-later.

## ClamAV (optional security-clamd image)

- Project: ClamAV — open-source antivirus engine
- Component: optional `security-clamd` image built from Debian ClamAV packages
- Upstream source: https://github.com/Cisco-Talos/clamav
- License: GNU General Public License version 2 (GPL-2.0)
- Distribution note: the optional image is built and distributed separately when enabled; preserve upstream copyright and license notices when redistributing the image.

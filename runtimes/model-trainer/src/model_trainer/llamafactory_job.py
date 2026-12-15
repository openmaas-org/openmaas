# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""兼容入口：保留 ``python -m model_trainer.llamafactory_job``。"""

from model_trainer.jobs.llamafactory import main

if __name__ == "__main__":
    raise SystemExit(main())

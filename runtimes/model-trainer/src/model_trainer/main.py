# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""兼容入口：保留 ``python -m model_trainer.main``。"""

from model_trainer.server.main import run

if __name__ == "__main__":
    run()

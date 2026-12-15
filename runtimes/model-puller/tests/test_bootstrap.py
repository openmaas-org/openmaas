"""启动韧性：ensure_bucket 失败不退出，带退避重试直至成功。"""

import asyncio

import model_puller.main as main_mod


class _FlakyUploader:
    def __init__(self):
        self.calls = 0

    def ensure_bucket(self):
        self.calls += 1
        if self.calls < 3:
            raise RuntimeError("S3 SignatureDoesNotMatch")


def test_ensure_bucket_retries_until_success(monkeypatch):
    ticks = []

    async def _fake_sleep(_delay):
        ticks.append(_delay)

    monkeypatch.setattr(main_mod.asyncio, "sleep", _fake_sleep)
    up = _FlakyUploader()

    async def run():
        await asyncio.wait_for(main_mod._ensure_bucket_loop(up, "maas-models"), timeout=1.0)

    asyncio.run(run())
    assert up.calls == 3
    assert ticks[:2] == [1.0, 2.0]

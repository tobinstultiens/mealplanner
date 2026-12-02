// Mocha gives a test 2 seconds unless told otherwise. The browser tests of this module wait for a real browser to draw
// Compose, which a slow or busy machine (a CI runner running them again without a network) does several times
// slower than a laptop, and a test that was fast enough to pass here failed there with "Timeout of 2000ms exceeded"
// and no word on what it waited for (issue 306). The limit is there to end a hung test, not to measure speed, so it is
// wide: the waits of the tests (TestDeadline) end by their own, shorter budget and name what did not come.
config.client = config.client || {};
config.client.mocha = Object.assign({}, config.client.mocha, { timeout: 20000 });

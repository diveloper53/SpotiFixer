(() => {
  const NATIVE_PORT_NAME = "spotifixer_headset";
  console.log("[headsetPause] loaded on", window.location.href);

  function pauseSpotifyPlayback() {
    const pauseButton = document.querySelector(
      'button[data-testid="control-button-playpause"]:has(path[d^="M2.7"])'
    );
    console.log("[headsetPause] pauseButton found:", Boolean(pauseButton));
    if (pauseButton) {
      pauseButton.click();
      console.log("[headsetPause] clicked pause");
      return true;
    }
    return false;
  }

  try {
    const port = browser.runtime.connectNative(NATIVE_PORT_NAME);
    console.log("[headsetPause] connected native port:", NATIVE_PORT_NAME);

    port.onMessage.addListener((msg) => {
      console.log("[headsetPause] onMessage:", msg);
      if (msg && msg.type === "pause_playback") {
        pauseSpotifyPlayback();
      }
    });

    port.onDisconnect.addListener(() => {
      console.log("[headsetPause] port disconnected");
    });
  } catch (err) {
    console.error("[headsetPause] connectNative error:", err);
  }
})();
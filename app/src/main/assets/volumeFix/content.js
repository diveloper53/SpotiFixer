(() => {
  const NATIVE_APP = "spotifixer_volume";
  const SPOTIFY_STEP = 0.0468757152666515;
  const SLIDER_SELECTOR = '[data-testid="volume-bar"] input[type="range"]';

  let mode = "sync"; // "sync" | "delta"
  let anchorFraction = 0.8;
  let ignoreNextEvent = false;
  let debounceTimer = null;

  function applyModeMessage(msg) {
    if (!msg || typeof msg !== "object") return;
    if (msg.type === "set_mode") {
      mode = msg.mode === "delta" ? "delta" : "sync";
      if (typeof msg.anchor === "number") {
        anchorFraction = Math.max(0, Math.min(1, msg.anchor));
      }
      console.log("[volumeSync] set_mode:", { mode, anchorFraction });
      if (mode === "delta") {
        ignoreNextEvent = true;
        setSpotifySliderVolume(anchorFraction);
        setTimeout(() => {
          ignoreNextEvent = false;
        }, 80);
      }
    }
  }

  function sendMessage(payload) {
    browser.runtime.sendNativeMessage(NATIVE_APP, payload).catch(() => {});
  }

  function getSlider() {
    return document.querySelector(SLIDER_SELECTOR);
  }

  function setSpotifySliderVolume(level0to1) {
    const clamped = Math.max(0, Math.min(1, level0to1));
    const slider = document.querySelector(
      '[data-testid="volume-bar"] input[type="range"]'
    );
    if (!slider) return false;

    const min = Number(slider.min || 0);
    const max = Number(slider.max || 1);
    const targetValue = min + clamped * (max - min);

    const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set;
    if (setter) {
      setter.call(slider, targetValue);
    } else {
      slider.value = targetValue;
    }

    slider.dispatchEvent(new Event('input', { bubbles: true }));
    slider.dispatchEvent(new Event('change', { bubbles: true }));
    return true;
  }

  function readFraction(slider) {
    if (!slider) return null;
    const min = Number(slider.min || 0);
    const max = Number(slider.max || 1);
    const val = Number(slider.value);
    if (!Number.isFinite(val)) return null;
    const span = max - min;
    return span > 0 ? Math.max(0, Math.min(1, (val - min) / span)) : 0;
  }

  function onSliderEvent() {
    if (ignoreNextEvent) return;
    const current = readFraction(getSlider());
    if (current === null) return;

    clearTimeout(debounceTimer);
    debounceTimer = setTimeout(() => {
      if (mode === "sync") {
        sendMessage({
          type: "volume_sync",
          volume: current
        });
      } else if (mode === "delta") {
        const diff = current - anchorFraction;
        const stepDelta = Math.round(diff / SPOTIFY_STEP);
        if (stepDelta !== 0) {
          sendMessage({
            type: "volume_delta",
            stepDelta,
            current,
            anchor: anchorFraction
          });

          ignoreNextEvent = true;
          setSpotifySliderVolume(anchorFraction);
          setTimeout(() => {
            ignoreNextEvent = false;
          }, 80);
        }
      }
    }, 50);
  }

  function bindSlider(root = document) {
    const slider =
      root.matches?.(SLIDER_SELECTOR) ? root : root.querySelector?.(SLIDER_SELECTOR);
    if (!slider || slider.dataset.sfSliderBound === "1") return;

    slider.dataset.sfSliderBound = "1";
    slider.addEventListener("input", onSliderEvent, { passive: true });
    slider.addEventListener("change", onSliderEvent, { passive: true });

    if (mode === "delta") {
      ignoreNextEvent = true;
      setSpotifySliderVolume(anchorFraction);
      setTimeout(() => {
        ignoreNextEvent = false;
      }, 80);
    }
  }

  browser.runtime.onMessage.addListener((msg) => {
    applyModeMessage(msg);
  });

  try {
    const port = browser.runtime.connectNative(NATIVE_APP);
    port.onMessage.addListener((msg) => {
      applyModeMessage(msg);
    });
  } catch (_) {}

  const observer = new MutationObserver((mutations) => {
    for (const m of mutations) {
      for (const node of m.addedNodes) {
        if (node.nodeType === Node.ELEMENT_NODE) {
          bindSlider(node);
        }
      }
    }
  });

  bindSlider(document);
  if (document.body) {
    observer.observe(document.body, { childList: true, subtree: true });
  }
})();
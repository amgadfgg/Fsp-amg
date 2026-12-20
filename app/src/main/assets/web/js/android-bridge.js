(() => {
  'use strict';
  if (!window.AndroidNative) return;

  // 1. Native Android TTS Polyfill for window.speechSynthesis
  const activeUtterances = new Map();
  let uttSeq = 0;

  class NativeSpeechSynthesisUtterance {
    constructor(text = '') {
      this.text = String(text);
      this.lang = 'de-DE';
      this.voice = null;
      this.volume = 1;
      this.rate = 1;
      this.pitch = 1;
      this.onstart = null;
      this.onend = null;
      this.onerror = null;
    }
  }

  const nativeSynth = {
    speaking: false,
    pending: false,
    paused: false,
    onvoiceschanged: null,
    getVoices() {
      try {
        return JSON.parse(window.AndroidNative.ttsGetVoices() || '[]');
      } catch {
        return [];
      }
    },
    speak(utterance) {
      if (!utterance || !utterance.text) return;
      const id = 'utt_' + (++uttSeq);
      activeUtterances.set(id, utterance);
      this.speaking = true;
      this.paused = false;
      const voiceName = utterance.voice ? (utterance.voice.name || '') : '';
      window.AndroidNative.ttsSpeak(
        id,
        String(utterance.text),
        Number(utterance.rate) || 1.0,
        Number(utterance.pitch) || 1.0,
        voiceName
      );
      if (typeof utterance.onstart === 'function') {
        try { utterance.onstart({ utterance }); } catch {}
      }
    },
    cancel() {
      activeUtterances.clear();
      this.speaking = false;
      this.paused = false;
      try { window.AndroidNative.ttsStop(); } catch {}
    },
    pause() {},
    resume() {}
  };

  window.__androidTtsEvent = function (id, type) {
    const u = activeUtterances.get(id);
    if (!u) return;
    activeUtterances.delete(id);
    if (activeUtterances.size === 0) nativeSynth.speaking = false;
    const fn = type === 'end' ? u.onend : u.onerror;
    if (typeof fn === 'function') {
      try { fn({ utterance: u, error: type }); } catch {}
    }
  };

  window.__androidTtsReady = function () {
    if (typeof nativeSynth.onvoiceschanged === 'function') {
      try { nativeSynth.onvoiceschanged(); } catch {}
    }
  };

  try {
    Object.defineProperty(window, 'speechSynthesis', {
      configurable: true,
      get: () => nativeSynth
    });
    window.SpeechSynthesisUtterance = NativeSpeechSynthesisUtterance;
  } catch {}

  // 2. Native Android German SpeechRecognition Polyfill
  let currentRec = null;
  class NativeSpeechRecognition {
    constructor() {
      this.lang = 'de-DE';
      this.onresult = null;
      this.onerror = null;
      this.onend = null;
    }
    start() {
      currentRec = this;
      window.AndroidNative.startSpeechRecognition(this.lang || 'de-DE');
    }
    stop() { currentRec = null; }
    abort() { currentRec = null; }
  }

  window.__androidSpeechResult = function (text) {
    const rec = currentRec;
    currentRec = null;
    if (!rec) return;
    if (typeof rec.onresult === 'function') {
      rec.onresult({ results: [[{ transcript: text, confidence: 1 }]] });
    }
    if (typeof rec.onend === 'function') rec.onend();
  };

  window.__androidSpeechError = function (err) {
    const rec = currentRec;
    currentRec = null;
    if (!rec) return;
    if (typeof rec.onerror === 'function') rec.onerror({ error: err || 'error' });
    if (typeof rec.onend === 'function') rec.onend();
  };

  window.SpeechRecognition = NativeSpeechRecognition;
  window.webkitSpeechRecognition = NativeSpeechRecognition;

  // 3. Cache text blobs & intercept <a download> so JSON backups save straight to Downloads
  const blobCache = new Map();
  const origCreateObjectURL = URL.createObjectURL.bind(URL);
  const origRevokeObjectURL = URL.revokeObjectURL.bind(URL);

  URL.createObjectURL = function (obj) {
    const url = origCreateObjectURL(obj);
    if (obj instanceof Blob && (!obj.type || /json|text/i.test(obj.type))) {
      obj.text().then(t => blobCache.set(url, { text: t, type: obj.type || 'application/json' })).catch(() => {});
    }
    return url;
  };
  URL.revokeObjectURL = function (url) {
    setTimeout(() => blobCache.delete(url), 5000);
    return origRevokeObjectURL(url);
  };

  const origAnchorClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (this.download && typeof this.href === 'string' && this.href.startsWith('blob:')) {
      const fileName = this.download;
      const cached = blobCache.get(this.href);
      if (cached) {
        window.AndroidNative.saveTextFile(fileName, cached.text, cached.type);
        return;
      }
      fetch(this.href)
        .then(r => r.text())
        .then(txt => window.AndroidNative.saveTextFile(fileName, txt, 'application/json'))
        .catch(() => origAnchorClick.call(this));
      return;
    }
    return origAnchorClick.call(this);
  };

  // 4. Native Android Print / Save PDF
  window.print = function () {
    const keepPrintClass = document.body.classList.contains('mm-print-mode');
    if (keepPrintClass) {
      setTimeout(() => document.body.classList.add('mm-print-mode'), 0);
      setTimeout(() => document.body.classList.remove('mm-print-mode'), 3000);
    }
    window.AndroidNative.printPage();
  };

  // 5. Smart Android Back Button Handler
  window.__androidHandleBack = function () {
    const dialogs = [...document.querySelectorAll('dialog[open]')];
    if (dialogs.length) {
      try { dialogs[dialogs.length - 1].close(); } catch {}
      return 'handled';
    }
    const modals = ['modal-account', 'modal-backup', 'modal-case', 'modal-term-popup'];
    for (const id of modals) {
      const el = document.getElementById(id);
      if (el && !el.classList.contains('hidden')) {
        el.classList.add('hidden');
        return 'handled';
      }
    }
    const pn = document.getElementById('personal-panel');
    if (pn && !pn.hidden) {
      pn.hidden = true;
      return 'handled';
    }
    const caseDetail = document.getElementById('case-detail-page');
    if (caseDetail && !caseDetail.classList.contains('hidden')) {
      history.back();
      return 'handled';
    }
    const mmDetail = document.getElementById('mm-detail');
    const viewMm = document.getElementById('view-mindmaps');
    if (viewMm && !viewMm.classList.contains('hidden') && mmDetail && !mmDetail.hidden) {
      document.getElementById('mm-back')?.click();
      return 'handled';
    }
    const home = document.getElementById('view-home');
    if (home && home.classList.contains('hidden')) {
      const homeBtn = document.querySelector('[data-nav="home"]');
      if (homeBtn) {
        homeBtn.click();
        return 'handled';
      }
    }
    return 'exit';
  };

  // 6. Sync Android Status/Nav Bar with Dark Mode
  const syncTheme = () => {
    const isDark = document.documentElement.classList.contains('dark');
    try { window.AndroidNative.setThemeMode(isDark); } catch {}
  };
  new MutationObserver(syncTheme).observe(document.documentElement, {
    attributes: true,
    attributeFilter: ['class']
  });
  document.addEventListener('DOMContentLoaded', syncTheme);
})();

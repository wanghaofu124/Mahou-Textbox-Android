(function () {
  "use strict";
  let target = {};
  let sendState = "idle";
  let sendStateTimer = 0;
  const qqButton = document.getElementById("qqButton");
  const qqButtonLabel = qqButton.querySelector("span");
  const idleSendLabel = "发到 QQ";
  const sendLabel = () => target.directSendSupported ? "发到当前 QQ 聊天" : "把图片保存到相册，再在 QQ 里选择发送";

  function resetSendButton() {
    sendState = "idle";
    qqButton.dataset.sendState = "idle";
    qqButtonLabel.textContent = idleSendLabel;
    qqButton.title = "";
    qqButton.setAttribute("aria-label", sendLabel());
    qqButton.disabled = !target.canSend;
  }

  window.receiveInputTarget = function (value) {
    try {
      const info = typeof value === "string" ? JSON.parse(value) : value;
      target = info;
      if (info.sending) window.setImeSendState("busy", "正在发到当前聊天…");
      else if (sendState !== "busy") resetSendButton();
      document.getElementById("readDraftButton").disabled = info.sensitive || !info.active;
      document.getElementById("inputTargetStatus").textContent = info.sensitive ? "安全输入" : info.canSend ? "当前聊天" : "图片台词";
    } catch (_) {}
  };
  window.onInputEnded = () => {
    window.closeAllOverlays?.();
    target.active = false;
    target.canSend = false;
    document.getElementById("inputTargetStatus").textContent = "图片台词";
    if (sendState !== "busy") resetSendButton();
    document.getElementById("readDraftButton").disabled = true;
  };
  window.receiveImeSendState = function (state, message) {
    clearTimeout(sendStateTimer);
    sendState = state;
    const labels = {
      busy: "处理中…",
      ready: "点+发送",
      submitted: "已发出",
      check: "查看聊天",
      error: "重试",
    };
    qqButton.dataset.sendState = state;
    qqButtonLabel.textContent = labels[state] || idleSendLabel;
    qqButton.title = message || "";
    qqButton.setAttribute("aria-label", message || sendLabel());
    qqButton.disabled = state === "busy" || state === "check" || !target.canSend;
    if (state !== "busy" && state !== "idle") {
      sendStateTimer = setTimeout(() => {
        if (sendState === state) resetSendButton();
      }, state === "ready" ? 6500 : 4000);
    }
  };
  document.getElementById("readDraftButton").addEventListener("click", () => window.AndroidBridge?.importCurrentDraft?.());
  document.getElementById("hideImeButton").addEventListener("click", () => window.AndroidBridge?.hidePanel?.());
  document.getElementById("previousKeyboardButton").addEventListener("click", () => window.AndroidBridge?.previousKeyboard?.());
  document.getElementById("imeEditorButton").addEventListener("click", () => window.AndroidBridge?.openMainEditor?.());
  window.setupImageDoubleTap(document.getElementById("preview"), () => window.AndroidBridge?.openCaptionEditor?.());
  window.AndroidBridge?.requestInputTarget?.();
})();

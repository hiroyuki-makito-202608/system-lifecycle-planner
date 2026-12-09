document.addEventListener("DOMContentLoaded", async () => {
  const message = document.getElementById("login-message");
  const params = new URLSearchParams(location.search);
  if (params.has("error")) {
    message.textContent = "ログインできませんでした。ユーザー名とパスワードを確認してください。";
    message.hidden = false;
  } else if (params.has("logout")) {
    message.textContent = "ログアウトしました。";
    message.hidden = false;
  }
  try {
    const response = await fetch("/api/csrf", { credentials: "same-origin" });
    if (!response.ok) throw new Error("CSRF token unavailable");
    const data = await response.json();
    document.getElementById("csrf-token").value = data.token;
    document.getElementById("login-button").disabled = false;
  } catch {
    message.textContent = "ログインの準備ができませんでした。ページを再読み込みしてください。";
    message.hidden = false;
  }
});

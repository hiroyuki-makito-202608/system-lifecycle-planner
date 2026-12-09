document.addEventListener("DOMContentLoaded", async () => {
  const button = document.getElementById("logout-button");
  try {
    const response = await fetch("/api/csrf", { credentials: "same-origin" });
    if (!response.ok) throw new Error("CSRF token unavailable");
    const data = await response.json();
    document.getElementById("logout-csrf-token").value = data.token;
    button.disabled = false;
  } catch {
    button.title = "ログアウトの準備ができません。ページを再読み込みしてください。";
  }
});

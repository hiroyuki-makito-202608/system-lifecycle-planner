const { test, expect } = require("@playwright/test");

const created = { systemId: null, componentIds: [], systemName: null };

test.beforeEach(async ({ page, baseURL }) => {
  const localOrigin = new URL(baseURL).origin;
  await page.route("**/*", async route => {
    if (new URL(route.request().url()).origin !== localOrigin) {
      await route.abort();
      return;
    }
    await route.continue();
  });
});

test.afterEach(async ({ page }) => {
  await removeTestData(page);
});

test("T11: 別構成要素の同日・7日・8日と同一構成要素の近接除外", async ({ page }) => {
  const username = process.env.DEMO_USERNAME;
  const password = process.env.DEMO_PASSWORD;
  expect(username, "ローカル .env に DEMO_USERNAME を設定してください").toBeTruthy();
  expect(password, "ローカル .env に DEMO_PASSWORD を設定してください").toBeTruthy();

  await page.goto("/");
  await page.getByLabel("ユーザー名").fill(username);
  await page.getByLabel("パスワード").fill(password);
  await page.getByRole("button", { name: "ログイン" }).click();
  await expect(page.getByRole("heading", { name: "ダッシュボード" })).toBeVisible();

  created.systemName = `T11-自動試験-${Date.now()}`;
  await page.goto("/#system-form/new");
  await page.locator("#system-name").fill(created.systemName);
  await page.getByRole("button", { name: "登録", exact: true }).click();
  await expect(page).toHaveURL(/#system\/\d+$/);
  created.systemId = Number(new URL(page.url()).hash.split("/")[1]);
  await expect(page.getByRole("heading", { name: created.systemName })).toBeVisible();

  const componentA = await addComponent(page, "対象A");
  created.componentIds.push(componentA);
  const componentB = await addComponent(page, "対象B");
  created.componentIds.push(componentB);

  await addWork(page, componentA, "A-4月5日", "2027-04-05", "2027-04-05");
  await addWork(page, componentB, "B-同日", "2027-04-05", "2027-04-05");

  let notices = await openNotices(page);
  await expect(notices).toContainText("同日作業があります");

  await editWork(page, componentB, "B-同日", "2027-04-12", "2027-04-12");
  notices = await openNotices(page);
  await expect(notices).toContainText("予定日が近接しています（7日間隔）");

  await editWork(page, componentB, "B-同日", "2027-04-13", "2027-04-13");
  notices = await openNotices(page);
  await expect(notices).not.toContainText("予定日が近接しています");
  await expect(notices).not.toContainText("同日作業があります");

  await deleteAllWorksAndPlan(page, componentB);
  await addWork(page, componentA, "A-4月12日", "2027-04-12", "2027-04-12");
  notices = await openNotices(page);
  await expect(notices).not.toContainText("予定日が近接しています");
});

async function addComponent(page, suffix) {
  await page.goto(`/#system/${created.systemId}`);
  await page.getByRole("link", { name: "構成要素を追加", exact: true }).click();
  await page.locator("#component-name").fill(`${created.systemName}-${suffix}`);
  await page.getByRole("button", { name: "登録", exact: true }).click();
  await expect(page).toHaveURL(/#component\/\d+$/);
  return Number(new URL(page.url()).hash.split("/")[1]);
}

async function addWork(page, componentId, name, start, end) {
  await page.goto(`/#component/${componentId}`);
  if (await page.locator(`[data-create-plan="${componentId}"]`).count()) {
    await page.locator(`[data-create-plan="${componentId}"]`).click();
    await expect(page.getByRole("link", { name: "作業予定を追加" })).toBeVisible();
  }
  await page.getByRole("link", { name: "作業予定を追加" }).click();
  await page.locator("#work-name").fill(`${created.systemName}-${name}`);
  await page.locator("#work-start").fill(start);
  await page.locator("#work-end").fill(end);
  await page.getByRole("button", { name: "保存", exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`#component/${componentId}$`));
}

async function editWork(page, componentId, namePart, start, end) {
  await page.goto(`/#component/${componentId}`);
  const row = page.getByRole("row").filter({ hasText: `${created.systemName}-${namePart}` });
  await row.getByRole("link", { name: "編集" }).click();
  await page.locator("#work-start").fill(start);
  await page.locator("#work-end").fill(end);
  await page.getByRole("button", { name: "保存", exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`#component/${componentId}$`));
}

async function openNotices(page) {
  await page.goto(`/#system/${created.systemId}`);
  const notices = page.locator("section.panel").filter({
    has: page.getByRole("heading", { name: "日程の確認ポイント" })
  });
  await expect(notices).toBeVisible();
  return notices;
}

async function deleteAllWorksAndPlan(page, componentId) {
  await page.goto(`/#component/${componentId}`);
  while (await page.locator("[data-delete-work]").count()) {
    const buttons = page.locator("[data-delete-work]");
    const count = await buttons.count();
    page.once("dialog", dialog => dialog.accept());
    await buttons.first().click();
    await expect(buttons).toHaveCount(count - 1);
  }
  const deletePlan = page.locator(`[data-delete-plan="${componentId}"]`);
  if (await deletePlan.count()) {
    page.once("dialog", dialog => dialog.accept());
    await deletePlan.click();
    await expect(deletePlan).toHaveCount(0);
  }
}

async function removeTestData(page) {
  if (!created.systemId) return;
  for (const componentId of [...created.componentIds].reverse()) {
    await page.goto(`/#component/${componentId}`);
    if (await page.locator("[data-delete-component]").count()) {
      await deleteAllWorksAndPlan(page, componentId);
      await page.goto(`/#component/${componentId}`);
      page.once("dialog", dialog => dialog.accept());
      await page.locator(`[data-delete-component="${componentId}"]`).click();
      await expect(page).toHaveURL(new RegExp(`#system/${created.systemId}$`));
    }
  }
  await page.goto(`/#system/${created.systemId}`);
  const deleteSystem = page.locator(`[data-delete-system="${created.systemId}"]`);
  if (await deleteSystem.count()) {
    page.once("dialog", dialog => dialog.accept());
    await deleteSystem.click();
    await expect(page).toHaveURL(/#systems$/);
  }
  created.systemId = null;
  created.componentIds = [];
  created.systemName = null;
}

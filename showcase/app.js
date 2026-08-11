const fallbackFacts = {
  tests: 56,
  suites: 25,
  ci: "PASS",
  migration: "V2",
  database: "PG 17"
};

function renderFacts(facts) {
  document.querySelectorAll("[data-fact]").forEach((element) => {
    const key = element.dataset.fact;
    if (facts[key] !== undefined) element.textContent = facts[key];
  });
}

fetch("project-facts.json")
  .then((response) => {
    if (!response.ok) throw new Error("facts unavailable");
    return response.json();
  })
  .then((document) => renderFacts(document.summary))
  .catch(() => renderFacts(fallbackFacts));

const copyButton = document.getElementById("copy-review");
const copyStatus = document.getElementById("copy-status");

copyButton.addEventListener("click", async () => {
  try {
    const response = await fetch("AI_REVIEW_PROMPT.md");
    if (!response.ok) throw new Error("prompt unavailable");
    const prompt = await response.text();
    await navigator.clipboard.writeText(prompt);
    copyStatus.textContent = "审查提示词已复制。请连同当前页面 URL 和 GitHub 仓库一起发送。";
  } catch (error) {
    copyStatus.textContent = "浏览器未允许复制，请点击“直接查看提示词”后手动复制。";
  }
});

document.getElementById("year").textContent = new Date().getFullYear();

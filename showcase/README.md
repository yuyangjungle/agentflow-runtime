# AgentFlow Runtime Showcase

This directory is a standalone static engineering showcase for the AgentFlow Runtime repository.

It intentionally does not proxy or emulate the Java backend. Recorded examples are labelled as recorded evidence, and current productionization boundaries are visible on the page.

## Local preview

```powershell
python -m http.server 4173 --directory showcase
```

Open `http://127.0.0.1:4173`.

## Verification inputs

- `project-facts.json` contains machine-readable claims, evidence pointers and limitations.
- `AI_REVIEW_PROMPT.md` asks another model to verify the site against repository code and tests.
- `vercel.json` applies security headers and contains no runtime secrets.

## Deployment

Run Vercel commands from this directory so the Java repository root is never treated as the static project root.

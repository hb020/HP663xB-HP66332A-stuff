---
applyTo: "**/*.py"
---
- Use type hints on public functions and docstrings in Google style.
- Prefer `pathlib.Path` over `os.path`.
- Avoid using wildcard imports; import only what is necessary.

## Python Comment Guidelines

- Comment the reasoning behind non-obvious design decisions and implementation choices.
- Comment all public functions, classes, and modules with docstrings explaining their purpose, parameters, return values, and any exceptions raised.
- Use type hints for function parameters and return values to improve code readability and facilitate static analysis.
- In the comments, when applicable, note the references to the relevant rules, recommendations, permissions and observations, as defined in the reference documents.
- Remove or adapt existing comments only if there is a high confidence that they are untrue or redundant.

## Linting and testing

- Python changes must pass `ruff check .` and `ruff format --check .`. These checks are mandatory before commits; the repository pre-commit hook enforces them.
- Use `# noqa: RULE` only when a rule conflicts with deliberate behaviour, and briefly explain the reason.
- Run the unit tests with `python -m unittest discover -s tests/unit` from the repository root.

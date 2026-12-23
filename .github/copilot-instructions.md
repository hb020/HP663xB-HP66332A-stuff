# Copilot instructions

## Conversation language used
  British English

## Coding guidelines

- Prefer clarity and maintainability over clever or overly concise code.
- Strive for consistency with existing code patterns and conventions within the project.
- Document any deviations from established patterns and conventions.
- Add focused tests for behaviour introduced or fixed by a change; documentation-only changes do not need tests unless documentation tests exist.
- Only make decisions when there is a clear and justified reason to do so, and document the rationale behind them. Ignore low confidence suggestions from tools or external sources unless verified.

## Linting and testing

- Python changes must pass `ruff check .` and `ruff format --check .`. These checks are mandatory before commits; the repository pre-commit hook enforces them.
- Use `# noqa: RULE` only when a rule conflicts with deliberate behaviour, and briefly explain the reason.
- Run the unit tests with `python -m unittest discover -s tests/unit` from the repository root.

## Comment guidelines

- Comment the reasoning behind non-obvious design decisions and implementation choices.
- Comment all public functions, classes, and modules with docstrings explaining their purpose, parameters, return values, and any exceptions raised.
- Use type hints for function parameters and return values to improve code readability and facilitate static analysis.
- In the comments, when applicable, note the references to the relevant rules, recommendations, permissions and observations, as defined in the reference documents.
- Remove or adapt existing comments only if there is a high confidence that they are untrue or redundant.
- Be concise and avoid unnecessary verbosity in the comments.
- Ensure comments add value and clarify the intent, rather than restating the obvious.

## Reference documents

- All reference documents are considered authoritative only if provided in `docs/`.

## project guidelines

- The goal of the project is to provide a new firmware for the HP663xB and HP66332A instruments, ensuring improved functionality, reliability, and maintainability.
- Ensure that all changes are thoroughly tested and documented to maintain high code quality and project reliability.
- All functionality added must be applied to both the HP663xB and HP66332A instruments.

## Ask and plan

- Use Ask mode, or ask a focused question, when requirements leave a meaningful
  design or behavior choice unresolved; don't silently choose between
  materially different approaches.
- Use Plan mode for multi-file or otherwise substantial changes: outline the
  implementation steps before editing, then carry out the plan unless the user
  asks only for a plan.
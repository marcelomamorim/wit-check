"""Data models for the WITCheck pipeline."""

from __future__ import annotations

from dataclasses import asdict, dataclass, field
from typing import Any


@dataclass
class ChangedMethod:
    file_path: str
    package_name: str
    class_name: str
    method_name: str
    signature: str
    start_line: int
    end_line: int
    changed_lines: list[int]
    source_code: str
    is_constructor: bool = False

    @property
    def qualified_name(self) -> str:
        prefix = f"{self.package_name}." if self.package_name else ""
        return f"{prefix}{self.class_name}.{self.method_name}"


@dataclass
class ExceptionGuard:
    exception_type: str
    category: str  # guarda_athrow | guarda_helper | tratador_catch | throws_decl
    condition: str
    line: int
    source: str  # "wit-json" | "static-source"


@dataclass
class WITContext:
    method: ChangedMethod
    guards: list[ExceptionGuard] = field(default_factory=list)
    wit_preconditions: list[str] = field(default_factory=list)
    has_exceptional_behavior: bool = False


@dataclass
class ValidationResult:
    status: str  # PASS | COMPILE_ERROR | TEST_FAIL | TIMEOUT | SKIPPED
    compile_output: str = ""
    run_output: str = ""
    duration_ms: int = 0
    command: str = ""


@dataclass
class MethodReport:
    qualified_name: str
    file_path: str
    strategy: str
    provider: str
    model: str
    guards: list[dict[str, Any]]
    wit_preconditions: list[str]
    prompt: str
    generated_test_name: str
    generated_code: str
    validation: dict[str, Any]

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)

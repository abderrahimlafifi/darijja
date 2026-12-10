"""Errors that carry a message safe to show to the user."""

from __future__ import annotations


class FileProblem(Exception):
    """A single file could not be converted. The message is shown in the UI."""

    def __init__(self, message: str, name: str = "") -> None:
        super().__init__(message)
        self.message = message
        self.name = name


def password_protected(name: str) -> FileProblem:
    return FileProblem(
        f"“{name}” is password-protected. Remove the password and try again, "
        "or use Convert to ZIP to keep it as is.",
        name,
    )


def corrupt(name: str) -> FileProblem:
    return FileProblem(
        f"“{name}” looks damaged or isn't a valid file, so it couldn't be converted. "
        "Try opening and saving it again, or use Convert to ZIP to keep it as is.",
        name,
    )


def too_slow(name: str) -> FileProblem:
    return FileProblem(
        f"“{name}” took too long to convert and was left out. "
        "Try a smaller file, or use Convert to ZIP to keep it as is.",
        name,
    )


def image_too_large(name: str) -> FileProblem:
    return FileProblem(
        f"“{name}” is too large an image to place on a page. "
        "Try a smaller version, or use Convert to ZIP to keep it as is.",
        name,
    )


def needs_libreoffice(name: str) -> FileProblem:
    return FileProblem(
        f"“{name}” needs LibreOffice to convert, and it isn't installed on this server.",
        name,
    )

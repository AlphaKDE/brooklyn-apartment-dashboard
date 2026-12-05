"""Pull rental listings out of StreetEasy / Zillow saved-search alert emails.

StreetEasy's terms forbid scraping, so the dashboard only reads the alert
emails you already receive. Emails come from IMAP (Gmail app password) or from
.eml files dropped into data/inbox/.
"""
from __future__ import annotations

import email
import imaplib
import re
from email.message import Message
from email.policy import default as default_policy
from pathlib import Path

from bs4 import BeautifulSoup

SOURCES = {
    "streeteasy": re.compile(r"streeteasy\.com", re.IGNORECASE),
    "zillow": re.compile(r"zillow\.com", re.IGNORECASE),
}
_PRICE = re.compile(r"\$\s?(\d{1,2},\d{3}|\d{4,5})(?!\d)")
_BEDS = re.compile(r"(\d+(?:\.\d)?)\s*(?:bd|beds?|br|bedrooms?)\b", re.IGNORECASE)
_STUDIO = re.compile(r"\bstudio\b", re.IGNORECASE)
_BATHS = re.compile(r"(\d+(?:\.\d)?)\s*(?:ba|baths?|bathrooms?)\b", re.IGNORECASE)
_ADDRESS = re.compile(
    r"\b\d+(?:-\d+)?[A-Z]?\s+(?:[A-Z0-9][\w'.]*\s+){0,4}?"
    r"(?:St|Street|Ave|Avenue|Av|Pl|Place|Rd|Road|Blvd|Boulevard|Pkwy|Parkway|Ct|Court|Dr|Drive|Ln|Lane|Ter|Terrace|Plz|Plaza|Sq|Square|Way|Row|Walk)\b\.?"
    r"(?:\s*(?:#|Apt\.?|Unit)\s*[\w-]+)?",
    re.IGNORECASE,
)
FEATURES = {
    "washer_dryer": re.compile(r"washer\s*/?\s*(?:and\s*)?dryer|\bw/d\b|in[- ]unit laundry", re.IGNORECASE),
    "gym": re.compile(r"\bgym\b|fitness", re.IGNORECASE),
    "doorman": re.compile(r"doorman|concierge", re.IGNORECASE),
    "no_fee": re.compile(r"no[- ]fee", re.IGNORECASE),
    "concession": re.compile(r"\d+\s*(?:months?|mos?)\s*free|free\s*month", re.IGNORECASE),
    "new_dev": re.compile(r"new development|new construction|brand[- ]new", re.IGNORECASE),
    "roof": re.compile(r"roof\s*(?:deck|top)", re.IGNORECASE),
}


def _source_of(msg: Message) -> str | None:
    sender = f"{msg.get('From', '')} {msg.get('Subject', '')}"
    for name, rx in SOURCES.items():
        if rx.search(sender):
            return name
    return None


def _html_body(msg: Message) -> str:
    part = msg.get_body(preferencelist=("html", "plain")) if hasattr(msg, "get_body") else None
    if part is None:
        return ""
    content = part.get_content()
    return content if part.get_content_type() == "text/html" else f"<pre>{content}</pre>"


def _card_text(anchor) -> str:
    """Climb from a listing link until the enclosing block mentions a price."""
    node = anchor
    for _ in range(8):
        text = node.get_text(" ", strip=True)
        if _PRICE.search(text):
            return text
        if node.parent is None:
            break
        node = node.parent
    return anchor.get_text(" ", strip=True)


def parse_card(text: str) -> dict:
    price = _PRICE.search(text)
    beds = _BEDS.search(text)
    baths = _BATHS.search(text)
    addr = _ADDRESS.search(_BATHS.sub(" ", _BEDS.sub(" ", _PRICE.sub(" ", text))))
    return {
        "price": int(price.group(1).replace(",", "")) if price else None,
        "beds": 0.0 if _STUDIO.search(text) and not beds else (float(beds.group(1)) if beds else None),
        "baths": float(baths.group(1)) if baths else None,
        "address": addr.group(0).strip() if addr else None,
        **{k: bool(rx.search(text)) for k, rx in FEATURES.items()},
    }


def parse_email_html(html: str, source: str) -> list[dict]:
    soup = BeautifulSoup(html, "lxml")
    seen, out = set(), []
    for a in soup.find_all("a", href=True):
        href = a["href"]
        if not SOURCES[source].search(href) and "click" not in href:
            continue
        card = _card_text(a)
        item = parse_card(card)
        if not item["price"] or not item["address"]:
            continue
        key = (item["address"].lower(), item["price"])
        if key in seen:
            continue
        seen.add(key)
        out.append({**item, "url": href, "source": source, "raw": card[:500]})
    return out


def parse_message(msg: Message) -> list[dict]:
    source = _source_of(msg)
    if not source:
        return []
    return parse_email_html(_html_body(msg), source)


def from_eml_dir(folder: str | Path) -> list[dict]:
    out = []
    for p in sorted(Path(folder).glob("*.eml")):
        msg = email.message_from_bytes(p.read_bytes(), policy=default_policy)
        out.extend(parse_message(msg))
    return out


def from_imap(user: str, app_password: str, since: str = "01-Dec-2026",
              host: str = "imap.gmail.com") -> list[dict]:
    """Read alert emails from Gmail. `since` uses IMAP date format (DD-Mon-YYYY)."""
    out = []
    with imaplib.IMAP4_SSL(host) as imap:
        imap.login(user, app_password)
        imap.select("INBOX", readonly=True)
        for sender in ("streeteasy.com", "zillow.com"):
            _, data = imap.search(None, f'(SINCE {since} FROM "{sender}")')
            for num in data[0].split():
                _, parts = imap.fetch(num, "(RFC822)")
                msg = email.message_from_bytes(parts[0][1], policy=default_policy)
                out.extend(parse_message(msg))
    return out

"""Apartment search dashboard. Run with:  streamlit run app.py"""
from __future__ import annotations

import os
import tempfile
from dataclasses import replace
from datetime import date

import pandas as pd
import streamlit as st
from dotenv import load_dotenv

from aptdash import db, listings, lotteries, pipeline, stabilized
from aptdash.commute import tier
from aptdash.config import DATA_DIR
from aptdash.scoring import score

load_dotenv()
st.set_page_config(page_title="Apartment search", layout="wide")
conn = db.connect()
settings = db.load_settings(conn)

# ---------------------------------------------------------------- sidebar
with st.sidebar:
    st.header("Targets")
    boroughs = st.multiselect("Boroughs", ["Brooklyn", "Manhattan"], default=settings.boroughs)
    ideal = st.number_input("Ideal share ($/mo)", 1000, 6000, settings.ideal_share, step=50)
    max_share = st.number_input("Max share with roommate ($/mo)", 1000, 6000, settings.max_share, step=50)
    max_solo = st.number_input("Max rent living alone ($/mo)", 1000, 8000, settings.max_solo_rent, step=50)
    max_commute = st.slider("Max commute (min)", 20, 60, int(settings.max_commute_min))
    require_wd = st.checkbox("Require in-unit washer/dryer", settings.require_washer_dryer)
    income = st.number_input("Annual income (for lotteries, stays on this computer)", 0, 1_000_000,
                             settings.annual_income or 0, step=1000)
    new = replace(settings, boroughs=boroughs, ideal_share=int(ideal), max_share=int(max_share),
                  max_solo_rent=int(max_solo), max_commute_min=float(max_commute),
                  require_washer_dryer=require_wd, annual_income=int(income) or None)
    if new != settings:
        db.save_settings(conn, new)
        settings = new

tab_listings, tab_lotteries, tab_roommates, tab_data = st.tabs(
    ["Listings", "Lotteries", "Roommates", "Data sources"])

# ---------------------------------------------------------------- listings
with tab_listings:
    rows = db.all_listings(conn)
    scored = []
    for r in rows:
        res = score(r, settings)
        scored.append({**r, "score": res.score, "passes": res.passes, "your_share": res.share,
                       "tier": tier(r["commute_min"]), "why_not": "; ".join(res.reasons),
                       "verify": "; ".join(res.flags)})
    df = pd.DataFrame(scored)
    show_all = st.toggle("Show listings that fail a hard filter", False)
    status_filter = st.multiselect("Status", ["new", "contacted", "touring", "applied", "passed"],
                                   default=["new", "contacted", "touring", "applied"])
    if df.empty:
        st.info("No listings yet. Pull alert emails or add one in the Data sources tab.")
    else:
        view = df if show_all else df[df["passes"]]
        view = view[view["status"].isin(status_filter)].sort_values("score", ascending=False)
        c1, c2, c3 = st.columns(3)
        c1.metric("Listings passing filters", int(df["passes"].sum()))
        c2.metric("Top score", f"{view['score'].max():.0f}" if not view.empty else "-")
        c3.metric("Rent-stabilized buildings", int(df["stabilized"].fillna(0).sum()))
        st.dataframe(
            view[["id", "score", "address", "neighborhood", "price", "beds", "your_share", "commute_min",
                  "tier", "commute_via", "washer_dryer", "gym", "stabilized", "no_fee", "status",
                  "verify", "why_not", "url"]],
            column_config={"url": st.column_config.LinkColumn("link"),
                           "price": st.column_config.NumberColumn(format="$%d"),
                           "your_share": st.column_config.NumberColumn(format="$%d")},
            hide_index=True, use_container_width=True)
        mapped = view.dropna(subset=["lat", "lon"])
        if not mapped.empty:
            st.map(mapped, latitude="lat", longitude="lon")

        st.subheader("Update a listing")
        ids = view["id"].tolist()
        if ids:
            pick = st.selectbox("Listing", ids, format_func=lambda i: df.loc[df.id == i, "address"].iloc[0])
            cur = df[df.id == pick].iloc[0]
            with st.form("edit"):
                status = st.selectbox("Status", ["new", "contacted", "touring", "applied", "passed"],
                                      index=["new", "contacted", "touring", "applied", "passed"].index(cur["status"]))
                wd = st.selectbox("In-unit washer/dryer", ["unknown", "yes", "no"],
                                  index=0 if not cur["wd_confirmed"] else (1 if cur["washer_dryer"] else 2))
                gym = st.checkbox("Gym", bool(cur["gym"]))
                notes = st.text_area("Notes", cur["notes"] or "")
                if st.form_submit_button("Save"):
                    db.update_listing(conn, int(pick), status=status, gym=int(gym), notes=notes,
                                      washer_dryer=None if wd == "unknown" else int(wd == "yes"),
                                      wd_confirmed=int(wd != "unknown"))
                    st.rerun()

# ---------------------------------------------------------------- lotteries
with tab_lotteries:
    st.caption("Open Housing Connect lotteries from NYC Open Data. Apply at housingconnect.nyc.gov.")
    if st.button("Refresh lotteries"):
        try:
            st.session_state["lotteries"] = lotteries.fetch_open(date.today())
        except Exception as e:  # noqa: BLE001
            st.error(f"Couldn't reach NYC Open Data: {e}")
    raw = st.session_state.get("lotteries")
    if raw is None:
        st.info("Click Refresh lotteries to load the current list.")
    else:
        lot = pd.DataFrame(lotteries.annotate(raw, settings.annual_income, settings.household_size,
                                              settings.boroughs))
        if settings.annual_income:
            pct = lotteries.ami_percent(settings.annual_income, settings.household_size)
            st.write(f"Your income is **{pct:.0f}% of AMI**, which is the "
                     f"**{lotteries.ami_category(settings.annual_income)}** income band.")
            only = st.toggle("Only lotteries with units in your band", True)
            if only and not lot.empty:
                lot = lot[lot["eligible"].eq(True)]
        else:
            st.warning("Enter your income in the sidebar to check eligibility.")
        st.dataframe(lot, column_config={"url": st.column_config.LinkColumn("apply")},
                     hide_index=True, use_container_width=True)

# ---------------------------------------------------------------- roommates
with tab_roommates:
    st.caption("Track roommate candidates. Edit cells directly; changes save automatically.")
    rm = pd.read_sql("SELECT * FROM roommates", conn)
    edited = st.data_editor(
        rm, num_rows="dynamic", hide_index=True, use_container_width=True,
        column_config={"id": None, "status": st.column_config.SelectboxColumn(
            options=["lead", "chatted", "met", "confirmed", "passed"])})
    if not edited.equals(rm):
        conn.execute("DELETE FROM roommates")
        edited.drop(columns=["id"]).dropna(subset=["name"]).to_sql("roommates", conn, if_exists="append", index=False)
        conn.commit()
        st.rerun()

# ---------------------------------------------------------------- data
with tab_data:
    st.subheader("Alert emails")
    user, pw = os.getenv("GMAIL_USER"), os.getenv("GMAIL_APP_PASSWORD")
    since = st.text_input("Read emails since (DD-Mon-YYYY)", "01-Dec-2026")
    if st.button("Pull StreetEasy / Zillow alerts from Gmail", disabled=not (user and pw)):
        with st.spinner("Reading inbox..."):
            found = listings.from_imap(user, pw, since)
            n_new, n_upd = pipeline.ingest(found, conn)
        st.success(f"{len(found)} listings found: {n_new} new, {n_upd} updated.")
    if not (user and pw):
        st.caption("Set GMAIL_USER and GMAIL_APP_PASSWORD in .env to enable this (see README).")
    inbox = DATA_DIR / "inbox"
    if st.button(f"Import .eml files from {inbox}"):
        found = listings.from_eml_dir(inbox) if inbox.exists() else []
        n_new, n_upd = pipeline.ingest(found, conn)
        st.success(f"{len(found)} listings found: {n_new} new, {n_upd} updated.")

    st.subheader("Add a listing by hand")
    with st.form("add"):
        addr = st.text_input("Address, with unit (e.g. 123 Bergen St #4B, Brooklyn)")
        url = st.text_input("Listing URL")
        c1, c2 = st.columns(2)
        price = c1.number_input("Total rent", 0, 30000, 0, step=50)
        beds = c2.number_input("Bedrooms (0 = studio)", 0.0, 6.0, 2.0, step=1.0)
        text = st.text_area("Paste the description (features are detected automatically)")
        if st.form_submit_button("Add") and addr and price:
            item = {"address": addr, "url": url, "price": int(price), "beds": beds, "source": "manual",
                    **{k: bool(rx.search(text)) for k, rx in listings.FEATURES.items()}}
            pipeline.ingest([item], conn)
            st.success("Added.")

    st.subheader("Rent-stabilized building lists")
    for borough in ["Brooklyn", "Manhattan"]:
        if st.button(f"Download and load {borough} list"):
            with st.spinner("Downloading and parsing the DHCR PDF (takes a minute)..."):
                path = stabilized.download(borough, os.path.join(tempfile.gettempdir(), f"dhcr-{borough}.pdf"))
                keys = stabilized.parse_pdf(path)
                db.replace_stabilized(conn, borough, keys)
                hits = pipeline.rematch_stabilized(conn)
            st.success(f"{len(keys):,} {borough} buildings loaded. {hits} of your listings match.")

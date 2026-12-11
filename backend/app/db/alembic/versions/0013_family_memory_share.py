"""Maga port M1: memory_family_share consent on the household (default off)."""

from __future__ import annotations

import sqlalchemy as sa
from alembic import op

revision = "0013_family_memory_share"
down_revision = "0012_family_letters"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column(
        "family_households",
        sa.Column(
            "consent_memory_share", sa.Boolean(), nullable=False, server_default=sa.false()
        ),
    )


def downgrade() -> None:
    op.drop_column("family_households", "consent_memory_share")

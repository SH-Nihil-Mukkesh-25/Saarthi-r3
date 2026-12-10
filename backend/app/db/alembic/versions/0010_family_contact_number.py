"""Memory M1.3: one-shot relay column for the family member's own number."""

from __future__ import annotations

import sqlalchemy as sa
from alembic import op

revision = "0010_family_contact_number"
down_revision = "0009_family_tasks"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column(
        "family_households",
        sa.Column("pending_contact_number", sa.String(length=16), nullable=True),
    )


def downgrade() -> None:
    op.drop_column("family_households", "pending_contact_number")

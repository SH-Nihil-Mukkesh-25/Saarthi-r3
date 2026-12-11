"""Maga port E04: medicine reminders the family queued for the phone's next poll."""

from __future__ import annotations

import sqlalchemy as sa
from alembic import op

revision = "0014_family_medicines"
down_revision = "0013_family_memory_share"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("family_households", sa.Column("pending_medicines", sa.JSON(), nullable=True))


def downgrade() -> None:
    op.drop_column("family_households", "pending_medicines")

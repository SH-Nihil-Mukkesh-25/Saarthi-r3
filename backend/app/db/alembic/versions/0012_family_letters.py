"""E12: daily letters, stored as counts per household per IST day."""

from __future__ import annotations

import sqlalchemy as sa
from alembic import op

revision = "0012_family_letters"
down_revision = "0011_family_members"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "family_letters",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
        sa.Column("family_id", sa.String(length=64), nullable=False),
        sa.Column("day", sa.String(length=10), nullable=False),
        sa.Column("counts", sa.JSON(), nullable=False),
        sa.Column(
            "created_at", sa.DateTime(timezone=True), server_default=sa.func.now()
        ),
        sa.UniqueConstraint("family_id", "day", name="uq_family_letters_day"),
    )
    op.create_index("ix_family_letters_family_id", "family_letters", ["family_id"])


def downgrade() -> None:
    op.drop_index("ix_family_letters_family_id", table_name="family_letters")
    op.drop_table("family_letters")

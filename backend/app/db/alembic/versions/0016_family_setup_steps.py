"""Maga port E19: the phone's setup steps on the household, for onboarding ticks."""

from __future__ import annotations

import sqlalchemy as sa
from alembic import op

revision = "0016_family_setup_steps"
down_revision = "0015_family_experts"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("family_households", sa.Column("setup_steps", sa.JSON(), nullable=True))


def downgrade() -> None:
    op.drop_column("family_households", "setup_steps")

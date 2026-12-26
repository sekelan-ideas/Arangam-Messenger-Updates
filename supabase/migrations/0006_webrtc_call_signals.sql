-- ============================================================================
-- Migration: 0006_webrtc_call_signals.sql
-- Purpose  : Create public.call_signals for WebRTC SDP/ICE signaling (DTLS-SRTP
--            peer-to-peer voice & video calls) with strict participant-only RLS,
--            and idempotently add public.messages, public.calls, and
--            public.call_signals to the supabase_realtime publication.
--
-- Risk     : LOW. Strictly additive table + idempotent publication check
--            (never errors with 42710 if a table is already in supabase_realtime).
--
-- Verify   :
--   1. SELECT tablename FROM pg_publication_tables
--       WHERE pubname = 'supabase_realtime'
--         AND tablename IN ('messages', 'calls', 'call_signals')
--       ORDER BY tablename;  -- expected: 3 rows
--   2. SELECT policyname, cmd FROM pg_policies
--       WHERE schemaname = 'public' AND tablename = 'call_signals'
--       ORDER BY cmd;        -- expected: 3 rows (DELETE, INSERT, SELECT)
-- ============================================================================

BEGIN;

CREATE TABLE IF NOT EXISTS public.call_signals (
    id bigserial PRIMARY KEY,
    call_id uuid NOT NULL REFERENCES public.calls(id) ON DELETE CASCADE,
    from_user uuid NOT NULL,
    kind text NOT NULL CHECK (kind IN ('offer', 'answer', 'ice', 'bye')),
    payload text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_call_signals_call_id
    ON public.call_signals (call_id, id);

ALTER TABLE public.call_signals ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS call_signals_select_participant ON public.call_signals;
DROP POLICY IF EXISTS call_signals_insert_participant ON public.call_signals;
DROP POLICY IF EXISTS call_signals_delete_participant ON public.call_signals;

CREATE POLICY call_signals_select_participant
    ON public.call_signals
    FOR SELECT
    TO authenticated
    USING (
        EXISTS (
            SELECT 1 FROM public.calls c
             WHERE c.id = call_signals.call_id
               AND (c.caller = auth.uid() OR c.callee = auth.uid())
        )
    );

CREATE POLICY call_signals_insert_participant
    ON public.call_signals
    FOR INSERT
    TO authenticated
    WITH CHECK (
        auth.uid() = from_user
        AND EXISTS (
            SELECT 1 FROM public.calls c
             WHERE c.id = call_signals.call_id
               AND (c.caller = auth.uid() OR c.callee = auth.uid())
        )
    );

CREATE POLICY call_signals_delete_participant
    ON public.call_signals
    FOR DELETE
    TO authenticated
    USING (
        EXISTS (
            SELECT 1 FROM public.calls c
             WHERE c.id = call_signals.call_id
               AND (c.caller = auth.uid() OR c.callee = auth.uid())
        )
    );

-- Idempotently ensure messages, calls, and call_signals are in supabase_realtime
DO $$
DECLARE
    tbl text;
BEGIN
    FOREACH tbl IN ARRAY ARRAY['messages', 'calls', 'call_signals']
    LOOP
        IF NOT EXISTS (
            SELECT 1
              FROM pg_publication_tables
             WHERE pubname = 'supabase_realtime'
               AND schemaname = 'public'
               AND tablename = tbl
        ) THEN
            EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', tbl);
        END IF;
    END LOOP;
END $$;


-- Delete abandoned call_signals rows older than 1 hour
CREATE OR REPLACE FUNCTION public.cleanup_abandoned_call_signals()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
BEGIN
    DELETE FROM public.call_signals
     WHERE created_at < now() - interval '1 hour';
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_call_signals_cleanup_stale ON public.call_signals;
CREATE TRIGGER trg_call_signals_cleanup_stale
    AFTER INSERT ON public.call_signals
    FOR EACH STATEMENT
    EXECUTE FUNCTION public.cleanup_abandoned_call_signals();

-- Also schedule hourly cleanup via pg_cron if the extension is enabled on this project
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pg_cron') THEN
        PERFORM cron.schedule(
            'sangam_cleanup_abandoned_call_signals',
            '0 * * * *',
            $job$DELETE FROM public.call_signals WHERE created_at < now() - interval '1 hour';$job$
        );
    END IF;
EXCEPTION WHEN OTHERS THEN
    -- pg_cron not available on this tier; AFTER INSERT trigger handles cleanup automatically
    NULL;
END $$;

COMMIT;

import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { renderRosterUI, isValidMatchResult, resolveHalUrl, transferCaptain } from './main.js';

describe('HATEOAS UI Contract Tests (ua.cdu.edu.fotius.fspm.valorant)', () => {
    beforeEach(() => {
        document.body.innerHTML = `
            <div id="auth-box"></div>
            <div id="user-select"></div>
            <div id="roster-header"></div>
            <div id="agents-grid"></div>
            <div id="hateoas-actions"></div>
        `;
    });

    it('GIVEN Roster response WITH _links.lock_in THEN renders Lock In button in DOM', () => {
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT", members: [],
            _links: { lock_in: { href: "/api/v1/rosters/r-101/lock", method: "POST" } }
        };
        renderRosterUI(mockRoster);
        const lockBtn = document.getElementById('lock-btn');
        expect(lockBtn).not.toBeNull();
        expect(lockBtn.textContent).toBe('LOCK IN ROSTER');
    });

    it("GIVEN null roster with reason 'unauthenticated' THEN shows Not Logged In prompt and pulses auth-box", () => {
        renderRosterUI(null, 'unauthenticated');
        const header = document.getElementById('roster-header');
        expect(header.textContent).toMatch(/Not Logged In/i);
        const gotoBtn = document.getElementById('goto-login-btn');
        expect(gotoBtn).not.toBeNull();
        expect(document.getElementById('auth-box').className).toMatch(/animate-pulse/);
    });

    it("GIVEN null roster with reason 'error' THEN clears any pulse and shows no login prompt", () => {
        renderRosterUI(null, 'error');
        const header = document.getElementById('roster-header');
        expect(header.innerHTML).toBe('');
        expect(document.getElementById('auth-box').className).not.toMatch(/animate-pulse/);
    });

    it('GIVEN authenticated roster THEN clears auth-box pulse left over from a prior prompt', () => {
        renderRosterUI(null, 'unauthenticated');
        expect(document.getElementById('auth-box').className).toMatch(/animate-pulse/);
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT", members: [],
            _links: {}
        };
        renderRosterUI(mockRoster);
        expect(document.getElementById('auth-box').className).not.toMatch(/animate-pulse/);
    });

    it('GIVEN ARCHIVED roster THEN renders UNARCHIVE ROSTER button', () => {
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "ARCHIVED", members: [],
            _links: { unarchive: { href: "/api/v1/rosters/r-101/unarchive", method: "POST" } }
        };
        renderRosterUI(mockRoster);
        const unarchiveBtn = Array.from(document.querySelectorAll('button')).find(b => b.textContent === 'UNARCHIVE ROSTER');
        expect(unarchiveBtn).not.toBeNull();
        expect(unarchiveBtn.className).toContain('bg-blue-600');
    });

    it('GIVEN DRAFT roster THEN does NOT render UNARCHIVE ROSTER button', () => {
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT", members: [],
            _links: {}
        };
        renderRosterUI(mockRoster);
        const unarchiveBtn = Array.from(document.querySelectorAll('button')).find(b => b.textContent === 'UNARCHIVE ROSTER');
        expect(unarchiveBtn).toBeUndefined();
    });

    it('GIVEN empty DRAFT roster (members: []) THEN renders 5 EMPTY slot placeholders', () => {
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT", members: [],
            _links: { self: { href: "/api/v1/rosters/r-101", method: "GET" } }
        };
        renderRosterUI(mockRoster);
        const grid = document.getElementById('agents-grid');
        expect(grid.innerHTML).toContain('SLOT #1 EMPTY');
        expect(grid.innerHTML).toContain('SLOT #5 EMPTY');
    });

    it('GIVEN roster response with MISSING members field (malformed) THEN does not crash and renders empty slots', () => {
        const malformedRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT",
            _links: { self: { href: "/api/v1/rosters/r-101", method: "GET" } }
        };
        expect(() => renderRosterUI(malformedRoster)).not.toThrow();
        expect(document.getElementById('agents-grid').innerHTML).toContain('SLOT #1 EMPTY');
    });
});

describe('Match submission result validation (no false success card)', () => {
    it('GIVEN a well-formed result THEN it is valid', () => {
        expect(isValidMatchResult({ matchId: 'm-1', deltaRR: 17, tierStatus: 'MAINTAINED' })).toBe(true);
    });

    it('GIVEN negative deltaRR THEN still valid', () => {
        expect(isValidMatchResult({ deltaRR: -12, tierStatus: 'DEMOTE' })).toBe(true);
    });

    it('GIVEN error body (no deltaRR/tierStatus) THEN invalid -> must NOT render green', () => {
        const errorBody = { _embedded: { errors: [{ message: 'Roster must be LOCKED' }] } };
        expect(isValidMatchResult(errorBody)).toBe(false);
    });

    it('GIVEN deltaRR missing or non-numeric THEN invalid', () => {
        expect(isValidMatchResult({ tierStatus: 'MAINTAINED' })).toBe(false);
        expect(isValidMatchResult({ deltaRR: 'not-a-number', tierStatus: 'MAINTAINED' })).toBe(false);
        expect(isValidMatchResult({ deltaRR: NaN, tierStatus: 'MAINTAINED' })).toBe(false);
    });

    it('GIVEN null/undefined body THEN invalid', () => {
        expect(isValidMatchResult(null)).toBe(false);
        expect(isValidMatchResult(undefined)).toBe(false);
        expect(isValidMatchResult({})).toBe(false);
    });
});

describe('resolveHalUrl (follow links, never rebuild routes)', () => {
    it('GIVEN an absolute cross-service href THEN used verbatim (frontend need not know the host)', () => {
        expect(resolveHalUrl('http://analytics.internal/api/v1/matches/submit'))
            .toBe('http://analytics.internal/api/v1/matches/submit');
        expect(resolveHalUrl('https://svc.gcp.example/submit'))
            .toBe('https://svc.gcp.example/submit');
    });

    it('GIVEN a service-relative href THEN prefixed with the roster service base', () => {
        const out = resolveHalUrl('/api/v1/rosters/r-101/lock');
        expect(out.endsWith('/api/v1/rosters/r-101/lock')).toBe(true);
        expect(out).not.toBe('/api/v1/rosters/r-101/lock'); // something was prefixed
    });
});

describe('Transfer captain (HATEOAS _links.transfer_captain + Re-GET)', () => {
    const TRANSFER_LINK = { href: '/api/v1/rosters/r-101/captain', method: 'PUT' };

    const draftRoster = (links) => ({
        id: 'r-101', captainId: 'p-001', mapName: 'Ascent', status: 'DRAFT',
        members: [
            { slot: 1, playerId: 'p-001', playerTag: 'ProGamer#EUW', agentKey: 'jett', roleType: 'CAPTAIN' },
            { slot: 2, playerId: 'p-002', playerTag: 'Tactician#UA', agentKey: 'omen', roleType: 'PLAYER' }
        ],
        _links: links
    });

    // Minimal fetch Response stand-in: the code only uses ok, status, text() and json()
    const fakeResponse = (status, body) => ({
        ok: status >= 200 && status < 300,
        status,
        text: async () => (body === undefined ? '' : JSON.stringify(body)),
        json: async () => body
    });

    let fetchMock;

    beforeEach(() => {
        document.body.innerHTML = `
            <div id="auth-box"></div>
            <div id="roster-header"></div>
            <div id="hateoas-actions"></div>
            <div id="captain-feedback"></div>
            <div id="agents-grid"></div>
        `;
        localStorage.setItem('jwt_token', 'jwt-token-for-ProGamer#EUW');
        fetchMock = vi.fn();
        vi.stubGlobal('fetch', fetchMock);
    });

    afterEach(() => {
        vi.unstubAllGlobals();
        localStorage.clear();
    });

    it('GIVEN _links.transfer_captain THEN renders MAKE CAPTAIN only for non-captain members', () => {
        renderRosterUI(draftRoster({ transfer_captain: TRANSFER_LINK }));
        const buttons = document.querySelectorAll('.make-captain-btn');
        expect(buttons.length).toBe(1);
        expect(buttons[0].dataset.playerId).toBe('p-002');
    });

    it('GIVEN no transfer_captain link THEN renders no MAKE CAPTAIN buttons (Pure View)', () => {
        renderRosterUI(draftRoster({ self: { href: '/api/v1/rosters/r-101', method: 'GET' } }));
        expect(document.querySelectorAll('.make-captain-btn').length).toBe(0);
    });

    it('GIVEN 200 OK THEN sends PUT from the link with newCaptainId and re-GETs the roster', async () => {
        const updated = draftRoster({});
        updated.captainId = 'p-002';
        fetchMock
            .mockResolvedValueOnce(fakeResponse(200))            // PUT /captain
            .mockResolvedValueOnce(fakeResponse(200, updated));  // Re-GET /rosters/r-101

        const result = await transferCaptain(TRANSFER_LINK, 'p-002');

        expect(result).toEqual({ ok: true, status: 200 });
        expect(fetchMock).toHaveBeenCalledTimes(2);

        const [putUrl, putOptions] = fetchMock.mock.calls[0];
        expect(putUrl.endsWith('/api/v1/rosters/r-101/captain')).toBe(true);
        expect(putOptions.method).toBe('PUT');
        expect(JSON.parse(putOptions.body)).toEqual({ newCaptainId: 'p-002' });
        expect(putOptions.headers.Authorization).toBe('Bearer jwt-token-for-ProGamer#EUW');

        const [getUrl, getOptions] = fetchMock.mock.calls[1];
        expect(getUrl.endsWith('/api/v1/rosters/r-101')).toBe(true);
        expect(getOptions.method).toBeUndefined(); // plain GET
        expect(document.getElementById('captain-feedback').textContent).toBe('');
    });

    it('GIVEN 400 Bad Request THEN shows the ErrorDto message and does not re-GET', async () => {
        fetchMock.mockResolvedValueOnce(fakeResponse(400, { code: 'SELF_CAPTAIN_TRANSFER', message: 'newCaptainId must differ from the current captain ID' }));

        const result = await transferCaptain(TRANSFER_LINK, 'p-001');

        expect(result).toMatchObject({ ok: false, status: 400, code: 'SELF_CAPTAIN_TRANSFER' });
        expect(fetchMock).toHaveBeenCalledTimes(1);
        const feedback = document.getElementById('captain-feedback');
        expect(feedback.textContent).toContain('Invalid Captain Transfer');
        expect(feedback.textContent).toContain('newCaptainId must differ');
    });

    it('GIVEN 403 Forbidden THEN shows "Only The Captain" and does not re-GET', async () => {
        fetchMock.mockResolvedValueOnce(fakeResponse(403, { code: 'FORBIDDEN_NOT_CAPTAIN', message: 'Only roster captain (p-001) can perform this action' }));

        const result = await transferCaptain(TRANSFER_LINK, 'p-003');

        expect(result).toMatchObject({ ok: false, status: 403, code: 'FORBIDDEN_NOT_CAPTAIN' });
        expect(fetchMock).toHaveBeenCalledTimes(1);
        expect(document.getElementById('captain-feedback').textContent).toContain('Only The Captain Can Do This');
    });

    it('GIVEN 409 Conflict THEN shows the conflict AND re-GETs to show the real roster state', async () => {
        const locked = draftRoster({ unlock: { href: '/api/v1/rosters/r-101/unlock', method: 'POST' } });
        locked.status = 'LOCKED';
        fetchMock
            .mockResolvedValueOnce(fakeResponse(409, { code: 'ROSTER_NOT_IN_DRAFT', message: 'Cannot transfer captain when roster status is LOCKED' }))
            .mockResolvedValueOnce(fakeResponse(200, locked));

        const result = await transferCaptain(TRANSFER_LINK, 'p-002');

        expect(result).toMatchObject({ ok: false, status: 409, code: 'ROSTER_NOT_IN_DRAFT' });
        expect(fetchMock).toHaveBeenCalledTimes(2);
        expect(document.getElementById('captain-feedback').textContent).toContain('Roster Is Not In Draft');
        expect(document.getElementById('roster-header').textContent).toContain('LOCKED');
        expect(document.querySelectorAll('.make-captain-btn').length).toBe(0); // no link -> no button
    });

    it('GIVEN error message with HTML THEN it is shown as text, not injected as markup', async () => {
        fetchMock.mockResolvedValueOnce(fakeResponse(400, { code: 'X', message: '<img src=x onerror=alert(1)>' }));

        await transferCaptain(TRANSFER_LINK, 'p-002');

        expect(document.querySelector('#captain-feedback img')).toBeNull();
    });
});

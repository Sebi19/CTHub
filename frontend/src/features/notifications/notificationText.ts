import dayjs from 'dayjs';
import relativeTime from 'dayjs/plugin/relativeTime';
import type { TFunction } from 'i18next';
import {
    IconBell,
    IconCalendarEvent,
    IconCalendarPlus,
    IconConfetti,
    IconSpeakerphone,
    IconTrophy,
    IconUsers,
    type Icon,
} from '@tabler/icons-react';
import { NotificationChannelDto, type NotificationDto, NotificationTypeDto } from '../../api/generated.ts';
import i18n from '../../i18n/config.ts';

dayjs.extend(relativeTime);

export interface NotificationText {
    title: string;
    body?: string;
}

/** Lists are newline-joined (spec §2), at most 5 entries; the matching *Count param carries the true total. */
function splitNames(value?: string): string[] {
    return value ? value.split('\n').filter(Boolean) : [];
}

/** Appends "+N" for any names not shown, mirroring the backend's NotificationTextRenderer#joinWithHidden. */
function joinWithHidden(names: string[], totalCount: number): string {
    const joined = names.join(', ');
    const hidden = Math.max(0, totalCount - names.length);
    return hidden > 0 ? `${joined} +${hidden}` : joined;
}

/** `DD.MM.YYYY` in German, `D MMM YYYY` elsewhere - same rendering as the backend's channels. */
function formatNotificationDate(isoDate: string, language: string): string {
    return language.startsWith('de') ? dayjs(isoDate).format('DD.MM.YYYY') : dayjs(isoDate).format('D MMM YYYY');
}

function renderEventUpdate(t: TFunction, params: Record<string, string>): NotificationText {
    const language = i18n.resolvedLanguage ?? 'de';
    const lines: string[] = [];

    if (params.status === 'REMOVED') {
        lines.push(t('app.notifications.types.EVENT_UPDATE.removed'));
    } else if (params.status === 'RELISTED') {
        lines.push(t('app.notifications.types.EVENT_UPDATE.relisted'));
    }

    if (params.dateChange === 'ANNOUNCED') {
        lines.push(t('app.notifications.types.EVENT_UPDATE.dateAnnounced', { date: formatNotificationDate(params.dateNew, language) }));
    } else if (params.dateChange === 'CHANGED') {
        lines.push(t('app.notifications.types.EVENT_UPDATE.dateChanged', {
            dateOld: formatNotificationDate(params.dateOld, language),
            dateNew: formatNotificationDate(params.dateNew, language),
        }));
    }

    if (params.locationChange === 'ANNOUNCED') {
        lines.push(t('app.notifications.types.EVENT_UPDATE.locationAnnounced', { location: params.locationNew }));
    } else if (params.locationChange === 'CHANGED') {
        lines.push(t('app.notifications.types.EVENT_UPDATE.locationChanged', { location: params.locationNew }));
    }

    // Followed teams get a dedicated, starred line and are excluded from the generic "N teams
    // registered/withdrew" lines below; the generic count still includes them (spec §2.1).
    const followed = new Set(splitNames(params.followedTeams));
    const addedTeams = splitNames(params.addedTeams);
    const removedTeams = splitNames(params.removedTeams);

    addedTeams.filter((name) => followed.has(name))
        .forEach((name) => lines.push(t('app.notifications.types.EVENT_UPDATE.followedRegistered', { name })));
    removedTeams.filter((name) => followed.has(name))
        .forEach((name) => lines.push(t('app.notifications.types.EVENT_UPDATE.followedWithdrew', { name })));

    const addedCount = Number(params.addedCount ?? '0');
    const remainingAdded = addedTeams.filter((name) => !followed.has(name));
    if (remainingAdded.length > 0) {
        lines.push(addedCount === 1
            ? t('app.notifications.types.EVENT_UPDATE.teamRegisteredOne', { names: joinWithHidden(remainingAdded, addedCount) })
            : t('app.notifications.types.EVENT_UPDATE.teamsRegisteredMany', { count: addedCount, names: joinWithHidden(remainingAdded, addedCount) }));
    }

    const removedCount = Number(params.removedCount ?? '0');
    const remainingRemoved = removedTeams.filter((name) => !followed.has(name));
    if (remainingRemoved.length > 0) {
        lines.push(removedCount === 1
            ? t('app.notifications.types.EVENT_UPDATE.teamWithdrewOne', { names: joinWithHidden(remainingRemoved, removedCount) })
            : t('app.notifications.types.EVENT_UPDATE.teamsWithdrewMany', { count: removedCount, names: joinWithHidden(remainingRemoved, removedCount) }));
    }

    return { title: params.competitionName, body: lines.join('\n') };
}

/** Mirrors the backend's {@code Nomination.AwardCategory}. */
type AwardCategory = 'CHAMPION' | 'RESEARCH' | 'CORE_VALUES' | 'ROBOT_DESIGN' | 'ROBOT_GAME' | 'COACHING';

function renderEventResults(t: TFunction, params: Record<string, string>): NotificationText {
    const lines: string[] = [];
    lines.push(t(params.kind === 'UPDATED'
        ? 'app.notifications.types.EVENT_RESULTS.updated'
        : 'app.notifications.types.EVENT_RESULTS.published'));

    const podium: string[] = [];
    for (let i = 0; params[`podium${i}Name`] !== undefined; i++) {
        podium.push(`${params[`podium${i}Place`]}. ${params[`podium${i}Name`]}`);
    }
    if (podium.length > 0) {
        lines.push(t('app.notifications.types.EVENT_RESULTS.podium', { podium: podium.join(' · ') }));
    }

    // Mirrors the backend's NotificationTextRenderer#renderEventResults
    for (let i = 0; params[`team${i}Name`] !== undefined; i++) {
        const name = params[`team${i}Name`];
        const details: string[] = [];
        const place = params[`team${i}Place`];
        if (place) details.push(t('app.notifications.types.EVENT_RESULTS.place', { place }));
        if (params[`team${i}Advancing`] === 'true') details.push(t('app.notifications.types.EVENT_RESULTS.advancing'));
        (params[`team${i}Awards`] ?? '').split(',').filter(Boolean).forEach((category) => details.push(
            t('app.notifications.types.EVENT_RESULTS.award', {
                award: t(`app.notifications.types.EVENT_RESULTS.awardCategory.${category as AwardCategory}`),
            })));
        const rank = params[`team${i}RobotGameRank`];
        if (rank) details.push(t('app.notifications.types.EVENT_RESULTS.robotGameRank', { rank }));

        lines.push(details.length > 0
            ? t('app.notifications.types.EVENT_RESULTS.team', { name, details: details.join(' · ') })
            : t('app.notifications.types.EVENT_RESULTS.teamOnly', { name }));
    }

    return { title: params.competitionName, body: lines.join('\n') };
}

function renderNewEvent(t: TFunction, params: Record<string, string>): NotificationText {
    const language = i18n.resolvedLanguage ?? 'de';

    if (params.competitionId) {
        const stage = t('app.competition.detail.type', { context: params.competitionType });
        const country = t('app.competition.teams.country', { context: params.country });
        return {
            title: t('app.notifications.types.NEW_EVENT.single.title', { competitionName: params.competitionName }),
            body: `${stage} · ${country} · ${formatNotificationDate(params.date, language)}`,
        };
    }

    const count = Number(params.count ?? '0');
    const names = splitNames(params.names);
    return {
        title: t('app.notifications.types.NEW_EVENT.summary.title', { count }),
        body: joinWithHidden(names, count),
    };
}

function renderTeamUpdate(t: TFunction, params: Record<string, string>): NotificationText {
    switch (params.kind) {
        case 'LINKED':
            return {
                title: params.profileName,
                body: t('app.notifications.types.TEAM_UPDATE.linked', {
                    seasonTeamName: params.seasonTeamName,
                    seasonId: params.seasonId,
                    profileName: params.profileName,
                }),
            };
        case 'UNLINKED':
            return {
                title: params.profileName,
                body: t('app.notifications.types.TEAM_UPDATE.unlinked', {
                    seasonTeamName: params.seasonTeamName,
                    seasonId: params.seasonId,
                    profileName: params.profileName,
                }),
            };
        case 'PROFILE_DELETED':
        default: {
            const teamCount = Number(params.teamCount ?? '0');
            return {
                title: params.profileName,
                body: t('app.notifications.types.TEAM_UPDATE.profileDeleted', {
                    profileName: params.profileName,
                    teamNames: joinWithHidden(splitNames(params.teamNames), teamCount),
                }),
            };
        }
    }
}

/** Notifications store a type plus parameters; the text is rendered here in the current language. */
export function getNotificationText(t: TFunction, notification: NotificationDto): NotificationText {
    const params = notification.params ?? {};
    switch (notification.type) {
        case NotificationTypeDto.WELCOME:
            return {
                title: t('app.notifications.types.WELCOME.title', { firstName: params.firstName ?? '' }),
                body: t('app.notifications.types.WELCOME.body'),
            };
        case NotificationTypeDto.ANNOUNCEMENT:
            // Free text written by an admin, already in its final form.
            return {
                title: params.title || t('app.notifications.types.ANNOUNCEMENT.title'),
                body: params.body,
            };
        case NotificationTypeDto.EVENT_UPDATE:
            return renderEventUpdate(t, params);
        case NotificationTypeDto.EVENT_RESULTS:
            return renderEventResults(t, params);
        case NotificationTypeDto.NEW_EVENT:
            return renderNewEvent(t, params);
        case NotificationTypeDto.TEAM_UPDATE:
            return renderTeamUpdate(t, params);
        default:
            return { title: t('app.notifications.types.unknown.title') };
    }
}

export function getNotificationTypeLabel(t: TFunction, type: NotificationTypeDto): { label: string; description: string } {
    switch (type) {
        case NotificationTypeDto.WELCOME:
            return { label: t('app.notifications.types.WELCOME.label'), description: t('app.notifications.types.WELCOME.description') };
        case NotificationTypeDto.ANNOUNCEMENT:
            return { label: t('app.notifications.types.ANNOUNCEMENT.label'), description: t('app.notifications.types.ANNOUNCEMENT.description') };
        case NotificationTypeDto.EVENT_UPDATE:
            return { label: t('app.notifications.types.EVENT_UPDATE.label'), description: t('app.notifications.types.EVENT_UPDATE.description') };
        case NotificationTypeDto.EVENT_RESULTS:
            return { label: t('app.notifications.types.EVENT_RESULTS.label'), description: t('app.notifications.types.EVENT_RESULTS.description') };
        case NotificationTypeDto.NEW_EVENT:
            return { label: t('app.notifications.types.NEW_EVENT.label'), description: t('app.notifications.types.NEW_EVENT.description') };
        case NotificationTypeDto.TEAM_UPDATE:
            return { label: t('app.notifications.types.TEAM_UPDATE.label'), description: t('app.notifications.types.TEAM_UPDATE.description') };
        default:
            return { label: t('app.notifications.types.unknown.title'), description: '' };
    }
}

export function getChannelLabel(t: TFunction, channel: NotificationChannelDto): string {
    switch (channel) {
        case NotificationChannelDto.EMAIL:
            return t('app.notifications.settings.channels.EMAIL');
        case NotificationChannelDto.PUSH:
            return t('app.notifications.settings.channels.PUSH');
        default:
            return channel;
    }
}

export function getNotificationIcon(type: NotificationTypeDto): { icon: Icon; color: string } {
    switch (type) {
        case NotificationTypeDto.WELCOME:
            return { icon: IconConfetti, color: 'green' };
        case NotificationTypeDto.ANNOUNCEMENT:
            return { icon: IconSpeakerphone, color: 'blue' };
        case NotificationTypeDto.EVENT_UPDATE:
            return { icon: IconCalendarEvent, color: 'orange' };
        case NotificationTypeDto.EVENT_RESULTS:
            return { icon: IconTrophy, color: 'yellow' };
        case NotificationTypeDto.NEW_EVENT:
            return { icon: IconCalendarPlus, color: 'teal' };
        case NotificationTypeDto.TEAM_UPDATE:
            return { icon: IconUsers, color: 'grape' };
        default:
            return { icon: IconBell, color: 'gray' };
    }
}

export function formatNotificationTime(createdAt: string): string {
    return dayjs(createdAt).fromNow();
}

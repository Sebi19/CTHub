import { useEffect, useState } from 'react';
import { Center, Group, Loader, Paper, Stack, Switch, Text, Title } from '@mantine/core';
import { TimeInput } from '@mantine/dates';
import { notifications as toasts } from '@mantine/notifications';
import { useTranslation } from 'react-i18next';
import { client } from '../../api.ts';
import type { NotificationSettingsDto } from '../../api/generated.ts';

// The DTO carries LocalTime as "HH:mm:ss"; <TimeInput> only understands "HH:mm".
const toInputValue = (time: string) => time.slice(0, 5);
const toDtoValue = (time: string) => `${time}:00`;

/** Settings-page card for the user's quiet-hours window (spec P7). Push-only; e-mail/in-app are unaffected. */
export function QuietHoursSection() {
    const { t } = useTranslation();

    const [settings, setSettings] = useState<NotificationSettingsDto | null>(null);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState(false);
    const [saving, setSaving] = useState(false);

    useEffect(() => {
        let cancelled = false;
        client.api.getNotificationSettings()
            .then(({ data }) => { if (!cancelled) setSettings(data); })
            .catch(() => { if (!cancelled) setError(true); })
            .finally(() => { if (!cancelled) setLoading(false); });
        return () => { cancelled = true; };
    }, []);

    const save = async (next: NotificationSettingsDto) => {
        const previous = settings;
        setSettings(next);
        setSaving(true);
        try {
            const { data } = await client.api.updateNotificationSettings(next);
            setSettings(data);
        } catch {
            setSettings(previous);
            toasts.show({ color: 'red', message: t('app.notifications.quiet_hours.save_error') });
        } finally {
            setSaving(false);
        }
    };

    if (loading) {
        return (
            <Paper withBorder radius="md" p="md">
                <Center><Loader size="sm" /></Center>
            </Paper>
        );
    }

    if (error || !settings) {
        return (
            <Paper withBorder radius="md" p="md">
                <Text c="red" size="sm">{t('app.notifications.quiet_hours.load_error')}</Text>
            </Paper>
        );
    }

    return (
        <Paper withBorder radius="md" p="md">
            <Stack gap="md">
                <div>
                    <Title order={4}>{t('app.notifications.quiet_hours.title')}</Title>
                    <Text size="sm" c="dimmed">{t('app.notifications.quiet_hours.description')}</Text>
                </div>

                <Switch
                    label={t('app.notifications.quiet_hours.switch_label')}
                    checked={settings.quietHoursEnabled}
                    disabled={saving}
                    onChange={(e) => void save({ ...settings, quietHoursEnabled: e.currentTarget.checked })}
                />

                <Group grow>
                    <TimeInput
                        label={t('app.notifications.quiet_hours.start_label')}
                        value={toInputValue(settings.quietStart)}
                        disabled={saving}
                        onChange={(e) => void save({ ...settings, quietStart: toDtoValue(e.currentTarget.value) })}
                    />
                    <TimeInput
                        label={t('app.notifications.quiet_hours.end_label')}
                        value={toInputValue(settings.quietEnd)}
                        disabled={saving}
                        onChange={(e) => void save({ ...settings, quietEnd: toDtoValue(e.currentTarget.value) })}
                    />
                </Group>
            </Stack>
        </Paper>
    );
}

import 'package:flutter/material.dart';

import '../../companion/companion_bridge.dart';
import '../../companion/family/family_link_api.dart';
import '../../companion/family/family_poller.dart';
import '../../companion/family/family_task_flow.dart';
import '../../companion/family/setup_report.dart';
import '../../companion/family/task_banner.dart';
import '../../companion/med/med_bridge.dart';
import '../../companion/voice_answer.dart';
import '../../companion/memory/memory_bridge.dart';
import '../../core/app_language.dart';
import '../../core/backend_api.dart';
import '../../core/med_reminders.dart';
import '../../core/saarthi_bridge.dart';
import '../../core/starter_curriculum.dart';
import '../conversation/chat_screen.dart';
import '../history/history_screen.dart';
import '../home/home_screen.dart';
import '../home/starter_curriculum_screen.dart';
import '../preferences/preferences_screen.dart';

/// Bottom-navigation shell: Home, Learn, History, Settings (target design).
class AppShell extends StatefulWidget {
  const AppShell({
    super.key,
    this.initialIndex = 0,
    this.accessibilityEnabled,
    this.familyPolling = true,
  });

  final int initialIndex;

  /// Test override passed to Home; null queries live permission status.
  final bool? accessibilityEnabled;

  /// Polls the family channel (Family Link) while the app is open. Off in widget tests.
  final bool familyPolling;

  @override
  State<AppShell> createState() => AppShellState();
}

class AppShellState extends State<AppShell> {
  static const home = 0, learn = 1, history = 2, settings = 3;
  late int _index = widget.initialIndex;

  /// Bumped when History / Learn are opened or a chat returns, so they re-read the phone's
  /// task log (a guide may have finished meanwhile).
  int _refresh = 0;

  FamilyPoller? _familyPoller;
  late final FamilyLinkApi _familyApi = SaarthiBackendApi.shared.familyLink();

  /// Maga port E19: the family's onboarding ticks, sent when they change.
  late final SetupReporter _setupReporter =
      SetupReporter(read: readSetupSteps, send: _familyApi.reportSetup);

  /// Accepted family lessons waiting for a verified finish: task id → (skill id, accepted at).
  final Map<String, (String, DateTime)> _awaitingDone = {};

  /// Accepted lessons already reported to the family as stopped.
  final Set<String> _stoppedReported = {};

  @override
  void initState() {
    super.initState();
    if (widget.familyPolling) {
      _familyPoller = FamilyPoller(
        api: _familyApi,
        say: _sayLine,
        onConnected: _onFamilyConnected,
        onContactNumber: _onFamilyNumber,
        onMedicine: _onFamilyMedicine,
        onTaskOffer: _offerFamilyTask,
        afterTick: _afterFamilyTick,
      )..start();
    }
    // Medicine: old Dart-only reminders move into the phone's engine once (idempotent).
    MedRemindersStore().migrate();
  }

  Future<void> _onFamilyConnected(String name, String? relation) async {
    await CompanionBridge.setFamilyLink(name: name);
    // Memory: remembered on this phone only, and only when memory_save is ON.
    await MemoryBridge.savePerson(name: name, relation: relation);
  }

  /// Memory M1.3: the family's own number, relayed once. The family link keeps it for
  /// "Shall I call your family?"; memory keeps it for "call my son" when memory_save is ON.
  /// Maga port E04: a reminder the family added. Saved as FAMILY, so it rings only while
  /// medicine_from_family is ON; the phone's own label rules apply in med.upsert.
  Future<void> _onFamilyMedicine(FamilyMedicine m) async {
    await MedBridge.upsert(
      id: m.id,
      label: m.label,
      times: m.times,
      purpose: m.purpose,
      days: m.days,
      source: 'family',
    );
  }

  Future<void> _onFamilyNumber(String number) async {
    await CompanionBridge.setFamilyLink(phone: number);
    final name = await MemoryBridge.saveFamilyNumber(number);
    if (name != null) await _sayLine('memory.number_saved', {'family': name});
  }

  Future<void> _offerFamilyTask(FamilyTaskOffer offer) async {
    if (!mounted) return;
    final lang = appLanguage.value;
    // A38: not in front, a banner over other apps; the invite waits until Saarthi is opened.
    await waitInFront(
      inFront: appInFront,
      untilInFront: untilAppInFront,
      showBanner: () async => CompanionBridge.showTaskBanner(
        title: 'Saarthi',
        line: pickLang(
          lang,
          en: '${offer.caregiverName.isEmpty ? 'Your family' : offer.caregiverName} sent you a lesson.',
          ta: '${offer.caregiverName.isEmpty ? 'உங்கள் குடும்பம்' : offer.caregiverName} ஒரு பாடம் அனுப்பியுள்ளார்.',
          hi: '${offer.caregiverName.isEmpty ? 'आपके परिवार' : offer.caregiverName} ने एक पाठ भेजा है।',
        ),
        open: pickLang(lang, en: 'Open', ta: 'திற', hi: 'खोलें'),
        later: pickLang(lang, en: 'Later', ta: 'பிறகு', hi: 'बाद में'),
      ),
      hideBanner: CompanionBridge.hideTaskBanner,
    );
    if (!mounted) return;
    DateTime? acceptedAt;
    final flow = FamilyTaskFlow(
      answer: (id, a) {
        if (a == 'accepted') {
          acceptedAt = DateTime.now();
          // Tracked from the yes: the guide can be stopped or finished while the chat screen
          // stays open, long before handle() returns.
          _awaitingDone[id] = (offer.skillId, acceptedAt!);
        }
        return _familyApi.answerTask(id, a);
      },
      askYesNo: (key, vars) async {
        final line = await CompanionBridge.getLine(key, lang.code, vars) ?? vars['skill'] ?? '';
        if (!mounted) return false;
        return askFamilyTaskDialog(
          context,
          line,
          () => SaarthiBridge.speak(line, lang.code),
          listen: () => _answerWindow(lang).listen(),
          stopListening: SaarthiBridge.stopVoiceInput,
        );
      },
      runGuide: (task) => _openChat(task.promptFor(lang), task: task),
      verifiedSince: _verifiedSince,
      say: (key, vars) async => _sayLine(key, vars),
    );
    final result = await flow.handle(offer, lang);
    if (result != FamilyTaskResult.startedUnverified) _awaitingDone.remove(offer.taskId);
  }

  /// A06/A18: one short listening turn after a yes/no question; never over media.
  AnswerWindow _answerWindow(AppLanguage lang) => AnswerWindow(
        mediaPlaying: SaarthiBridge.isMediaPlaying,
        stop: SaarthiBridge.stopVoiceInput,
        hear: () async {
          final heard = await SaarthiBridge.listenAndTranscribe(lang.code);
          if (heard == null) return null;
          if (heard.text != null) return heard.text;
          final wav = heard.wav;
          return wav == null ? null : SaarthiBackendApi.shared.transcribeVoice(wav, lang);
        },
      );

  static Future<bool> _verifiedSince(String skillId, DateTime since) async =>
      FamilyTaskFlow.hasVerified(await SaarthiBridge.getTaskOutcomes(), skillId, since);

  /// A guide can finish after the chat screen closed; report done once the log shows it.
  /// Every poll: finish accepted lessons, then ask the phone to send queued family events.
  Future<void> _afterFamilyTick() async {
    await _checkAwaitingDone();
    await MedBridge.flush();
    await _setupReporter.tick();
  }

  Future<void> _checkAwaitingDone() async {
    if (_awaitingDone.isEmpty) return;
    final outcomes = await SaarthiBridge.getTaskOutcomes();
    for (final entry in _awaitingDone.entries.toList()) {
      final (skillId, since) = entry.value;
      if (FamilyTaskFlow.hasVerified(outcomes, skillId, since)) {
        if (await _familyApi.answerTask(entry.key, 'done')) _awaitingDone.remove(entry.key);
        continue;
      }
      // Stopped partway: the family sees "Stopped" instead of "Learning now". The lesson stays
      // awaited, so finishing it later still reports done.
      if (!_stoppedReported.contains(entry.key) &&
          FamilyTaskFlow.hasStopped(outcomes, skillId, since) &&
          await _familyApi.answerTask(entry.key, 'stopped')) {
        _stoppedReported.add(entry.key);
      }
    }
  }

  @override
  void dispose() {
    _familyPoller?.stop();
    super.dispose();
  }

  /// Speaks a vetted template line in the app language.
  Future<bool> _sayLine(String key, Map<String, String> vars) async {
    final code = appLanguage.value.code;
    final text = await CompanionBridge.getLine(key, code, vars);
    if (text == null) return false;
    await SaarthiBridge.speak(text, code);
    return true;
  }

  void select(int index) => setState(() {
        _index = index;
        if (index == history || index == learn) _refresh++;
      });

  Future<void> _openChat(String prompt, {CurriculumTask? task}) async {
    final lang = appLanguage.value;
    await Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => ChatScreen(
          initialPrompt: prompt,
          curriculumTaskId: task?.id,
          curriculumTaskTitle: task?.titleFor(lang),
        ),
      ),
    );
    if (mounted) setState(() => _refresh++);
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        final tabs = <Widget>[
          HomeScreen(accessibilityEnabled: widget.accessibilityEnabled, onOpenTab: select),
          StarterCurriculumScreen(
            key: ValueKey('learn_$_refresh'),
            onSelectTask: _openChat,
            onSelectCurriculumTask: (task, prompt) => _openChat(prompt, task: task),
          ),
          HistoryScreen(key: ValueKey('history_$_refresh')),
          const PreferencesScreen(),
        ];
        return Scaffold(
          body: IndexedStack(index: _index, children: tabs),
          bottomNavigationBar: NavigationBar(
            selectedIndex: _index,
            onDestinationSelected: select,
            labelBehavior: NavigationDestinationLabelBehavior.alwaysShow,
            destinations: [
              NavigationDestination(
                icon: const Icon(Icons.home_outlined),
                selectedIcon: const Icon(Icons.home_rounded),
                label: pickLang(lang, en: 'Home', ta: 'முகப்பு', hi: 'होम'),
              ),
              NavigationDestination(
                icon: const Icon(Icons.menu_book_outlined),
                selectedIcon: const Icon(Icons.menu_book_rounded),
                label: pickLang(lang, en: 'Learn', ta: 'கற்க', hi: 'सीखें'),
              ),
              NavigationDestination(
                icon: const Icon(Icons.history_rounded),
                selectedIcon: const Icon(Icons.history_toggle_off_rounded),
                label: pickLang(lang, en: 'History', ta: 'வரலாறு', hi: 'इतिहास'),
              ),
              NavigationDestination(
                icon: const Icon(Icons.settings_outlined),
                selectedIcon: const Icon(Icons.settings_rounded),
                label: pickLang(lang, en: 'Settings', ta: 'அமைப்புகள்', hi: 'सेटिंग्स'),
              ),
            ],
          ),
        );
      },
    );
  }
}

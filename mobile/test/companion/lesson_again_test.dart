import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/companion/lesson_again.dart';
import 'package:saarthi/core/starter_curriculum.dart';

void main() {
  final first = StarterCurriculum.items[0];
  final second = StarterCurriculum.items[1];

  test('recognises asks for the last lesson in EN, TA and HI', () {
    expect(LessonAgain.matches('show me that lesson again'), isTrue);
    expect(LessonAgain.matches('Do it again'), isTrue);
    expect(LessonAgain.matches('அதே பாடம் மீண்டும் காட்டு'), isTrue);
    expect(LessonAgain.matches('वही पाठ फिर से'), isTrue);
    expect(LessonAgain.matches('how do I make a video call'), isFalse);
  });

  test('picks the newest verified curriculum lesson', () {
    final outcomes = [
      {'outcome': 'STOPPED', 'taskId': second.id},
      {'outcome': 'VERIFIED', 'taskId': null},
      {'outcome': 'VERIFIED', 'taskId': first.id},
      {'outcome': 'VERIFIED', 'taskId': second.id},
    ];
    expect(LessonAgain.lastVerified(outcomes)?.id, first.id);
  });

  test('nothing verified means nothing to repeat', () {
    expect(LessonAgain.lastVerified([{'outcome': 'ALREADY_DONE', 'taskId': first.id}]), isNull);
    expect(LessonAgain.lastVerified([]), isNull);
  });
}

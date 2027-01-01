import 'package:flutter/painting.dart';

/// The text size chosen in the app, on top of the one chosen for the phone.
class OwnTextScaler extends TextScaler {
  new(this.phone, this.own) : textScaleFactor = own.scale(phone.scale(14)) / 14;

  final TextScaler phone;
  final TextScaler own;

  /// Twice the size is the most that the screens are made for.
  static TextScaler on(TextScaler phone, TextScaler own) =>
      OwnTextScaler(phone, own).clamp(maxScaleFactor: 2);

  @override
  double scale(double fontSize) => own.scale(phone.scale(fontSize));

  @override
  // Flutter compares this number to see that the size changed. The phone's
  // scaler answers with the size of now, so it is kept from the start.
  final double textScaleFactor;

  @override
  bool operator ==(Object other) =>
      other is OwnTextScaler && other.phone == phone && other.own == own;

  @override
  int get hashCode => Object.hash(phone, own);
}

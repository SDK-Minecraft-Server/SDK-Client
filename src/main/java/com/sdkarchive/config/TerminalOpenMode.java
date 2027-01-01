package com.sdkarchive.config;

import fi.dy.masa.malilib.config.IConfigOptionListEntry;
import fi.dy.masa.malilib.util.StringUtils;

import java.util.Locale;

public enum TerminalOpenMode implements IConfigOptionListEntry {
	CLOSED, OPEN, REMEMBER;

	@Override
	public String getStringValue() {
		return name().toLowerCase(Locale.ROOT);
	}

	@Override
	public String getDisplayName() {
		return StringUtils.translate("sdk-client.open_mode." + getStringValue());
	}

	@Override
	public TerminalOpenMode cycle(boolean forward) {
		var options = values();
		return options[Math.floorMod(ordinal() + (forward ? 1 : -1), options.length)];
	}

	@Override
	public TerminalOpenMode fromString(String value) {
		for (var option : values()) {
			if (option.getStringValue().equalsIgnoreCase(value)) {
				return option;
			}
		}
		return CLOSED;
	}
}

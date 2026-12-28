package com.sdkarchive.config;

import fi.dy.masa.malilib.config.IConfigOptionListEntry;
import fi.dy.masa.malilib.util.StringUtils;

import java.util.Locale;

public enum TerminalSort implements IConfigOptionListEntry {
	SLOT, COUNT_DESC, COUNT_ASC, NAME_ASC, NAME_DESC, ID;

	@Override
	public String getStringValue() {
		return name().toLowerCase(Locale.ROOT);
	}

	@Override
	public String getDisplayName() {
		return StringUtils.translate("sdk-client.sort." + getStringValue());
	}

	@Override
	public TerminalSort cycle(boolean forward) {
		var options = values();
		return options[Math.floorMod(ordinal() + (forward ? 1 : -1), options.length)];
	}

	@Override
	public TerminalSort fromString(String value) {
		for (var option : values()) {
			if (option.getStringValue().equalsIgnoreCase(value)) {
				return option;
			}
		}
		return SLOT;
	}
}

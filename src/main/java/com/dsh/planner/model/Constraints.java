package com.dsh.planner.model;

import java.util.List;
import java.util.Map;

public class Constraints {

    private Week week;

    private Map<String, List<List<String>>> available_hours;

    private double daily_work_limit_hours;

    private List<String> priority_levels;

    private List<String> notes;

    public Constraints() {
    }

    public Week getWeek() {
        return week;
    }

    public void setWeek(Week week) {
        this.week = week;
    }

    public Map<String, List<List<String>>> getAvailable_hours() {
        return available_hours;
    }

    public void setAvailable_hours(
            Map<String, List<List<String>>> available_hours) {
        this.available_hours = available_hours;
    }

    public double getDaily_work_limit_hours() {
        return daily_work_limit_hours;
    }

    public void setDaily_work_limit_hours(
            double daily_work_limit_hours) {
        this.daily_work_limit_hours = daily_work_limit_hours;
    }

    public List<String> getPriority_levels() {
        return priority_levels;
    }

    public void setPriority_levels(
            List<String> priority_levels) {
        this.priority_levels = priority_levels;
    }

    public List<String> getNotes() {
        return notes;
    }

    public void setNotes(List<String> notes) {
        this.notes = notes;
    }

    @Override
    public String toString() {
        return "Constraints{" +
                "week=" + week +
                ", available_hours=" + available_hours +
                ", daily_work_limit_hours=" +
                daily_work_limit_hours +
                ", priority_levels=" + priority_levels +
                ", notes=" + notes +
                '}';
    }

    public static class Week {

        private String start;
        private String end;
        private String note;

        public Week() {
        }

        public String getStart() {
            return start;
        }

        public void setStart(String start) {
            this.start = start;
        }

        public String getEnd() {
            return end;
        }

        public void setEnd(String end) {
            this.end = end;
        }

        public String getNote() {
            return note;
        }

        public void setNote(String note) {
            this.note = note;
        }

        @Override
        public String toString() {
            return "Week{" +
                    "start='" + start + '\'' +
                    ", end='" + end + '\'' +
                    ", note='" + note + '\'' +
                    '}';
        }
    }
}
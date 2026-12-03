package com.bitwig.mods.recipelab;

public final class TextPagesTest {
    static int checks;
    static void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    public static void main(String[] args) {
        for(int lines:new int[]{0,1,2,234})for(double height:new double[]{-5,24,71,1000,10000}) {
            double offset=0;boolean[] seen=new boolean[lines];
            int visits=0;
            while(true) {
                var page=TextPages.at(offset,lines,24,height);
                for(int line=page.firstLine();line<lines && (line-page.firstLine())*24-page.remainder()<page.viewport();line++)seen[line]=true;
                if(page.next()==page.offset())break;
                check(++visits<=lines+1,"Navigation terminates");offset=page.next();
            }
            for(boolean value:seen)check(value,"No lines skipped, even in a short viewport");
            var end=TextPages.at(offset,lines,24,height);
            check(end.next()==end.offset(),"Next disabled at end");
            check(end.previous()>=0 && end.previous()<=end.offset(),"Previous bounded");
        }
        var old=TextPages.at(100000,234,24,100);
        check(TextPages.at(old.offset(),2,24,1000).offset()==0,"Content shrink clamps stale offset");
        check(TextPages.at(old.offset(),234,24,10000).offset()==0,"Window growth clamps stale offset");
        check(TextPages.at(-10,234,24,100).offset()==0,"Negative offset clamps");
        var fractional=TextPages.at(30.5,234,30,99.5);
        check(fractional.firstLine()==1 && fractional.remainder()==.5,"Fractional UI scaling");
        System.out.println("TEXT_PAGES_TEST_OK checks="+checks);
    }
}
